package com.downloader.engine.torrent;

import com.downloader.engine.ManagedDownloadTask;
import com.downloader.engine.TaskListener;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import com.downloader.model.TorrentFileProgress;
import com.downloader.model.TorrentPeer;
import com.downloader.playback.TorrentPlaybackService;
import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.SaveResumeDataAlert;
import com.frostwire.jlibtorrent.alerts.SaveResumeDataFailedAlert;
import com.frostwire.jlibtorrent.swig.error_code;
import com.frostwire.jlibtorrent.swig.libtorrent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Semaphore;

/** A torrent transfer within a shared native session. */
public final class TorrentDownloadTask implements ManagedDownloadTask {
    private final Download download;
    private final TaskListener listener;
    private final int seedMinutes;
    private final int uploadKiBps;
    private final Semaphore seedSlots;
    private final TorrentSession sessions;
    private final boolean ownsSession;
    private final TorrentPlaybackService playback;
    private volatile boolean pause;
    private volatile boolean cancel;
    private volatile CompletableFuture<byte[]> pendingResume;
    private double seedRatio;
    public TorrentDownloadTask withSeedRatio(double ratio) {
        seedRatio = Math.max(0, ratio);
        return this;
    }

    public TorrentDownloadTask(Download download, TaskListener listener) {
        this(download, listener, 0, 0, new Semaphore(0));
    }
    public TorrentDownloadTask(Download download, TaskListener listener, int seedMinutes, int uploadKiBps, Semaphore seedSlots) {
        this(download, listener, seedMinutes, uploadKiBps, seedSlots, new TorrentSession(), true, null);
    }
    public TorrentDownloadTask(Download download, TaskListener listener, int seedMinutes, int uploadKiBps,
                               Semaphore seedSlots, TorrentSession sessions) {
        this(download, listener, seedMinutes, uploadKiBps, seedSlots, sessions, false, null);
    }
    public TorrentDownloadTask(Download download, TaskListener listener, int seedMinutes, int uploadKiBps,
                               Semaphore seedSlots, TorrentSession sessions, TorrentPlaybackService playback) {
        this(download, listener, seedMinutes, uploadKiBps, seedSlots, sessions, false, playback);
    }
    private TorrentDownloadTask(Download download, TaskListener listener, int seedMinutes, int uploadKiBps,
                                Semaphore seedSlots, TorrentSession sessions, boolean ownsSession, TorrentPlaybackService playback) {
        this.download = download;
        this.listener = listener;
        this.seedMinutes = seedMinutes;
        this.uploadKiBps = uploadKiBps;
        this.seedSlots = seedSlots;
        this.sessions = sessions;
        this.ownsSession = ownsSession;
        this.playback = playback;
    }
    @Override public Download getDownload() { return download; }
    @Override public void requestPause() { pause = true; }
    @Override public void requestCancel() { cancel = true; }

    @Override public void run() {
        SessionManager session = null;
        TorrentHandle handle = null;
        AlertListener alerts = null;
        boolean finished = false;
        boolean seedSlot = false;
        boolean recheck = download.isTorrentRecheck();
        try {
            if (pause || cancel) return;
            download.setStatus(DownloadStatus.CONNECTING);
            listener.onDownloadUpdated(download);
            session = sessions.get();
            Path destination = Path.of(download.getDestinationDirectory()).toAbsolutePath();
            Files.createDirectories(destination);
            AddTorrentParams params = createParams(destination);
            if (recheck) {
                TorrentInfo info = params.torrentInfo();
                if (info == null) throw new IllegalStateException("Torrent metadata is required for recheck.");
                // A fresh set of parameters forces a disk scan without trusting saved piece state.
                params = AddTorrentParams.createInstance();
                params.torrentInfo(info);
                params.savePath(destination.toString());
                if (!download.getSelectedFiles().isEmpty()) {
                    Priority[] priorities = Priority.array(Priority.IGNORE, info.numFiles());
                    for (int index : download.getSelectedFiles())
                        if (index >= 0 && index < priorities.length) priorities[index] = Priority.NORMAL;
                    params.filePriorities(priorities);
                }
                params.flags(params.flags().or_(libtorrent.getUpload_mode()));
            } else if (download.isTorrentSelectionPending()) {
                params.flags(params.flags().or_(libtorrent.getUpload_mode()));
            } else params.flags(params.flags().and_(libtorrent.getUpload_mode().inv()));
            params.flags(params.flags().and_(libtorrent.getAuto_managed().inv())
                    .and_(libtorrent.getPaused().inv()).or_(libtorrent.getDuplicate_is_error()));
            sessions.awaitLookupCleanup(params.infoHash());
            error_code error = new error_code();
            var nativeHandle = session.swig().add_torrent(params.swig(), error);
            if (error.value() != 0 || !nativeHandle.is_valid()) throw new IllegalStateException(error.message());
            handle = new TorrentHandle(nativeHandle);
            boolean wasSelectionPending = download.isTorrentSelectionPending();
            if (!recheck && !wasSelectionPending && playback != null) {
                playback.attach(download.getId(), handle, session, destination, download.getSelectedFiles());
            }
            String hash = handle.infoHash().toString();
            if (uploadKiBps > 0) handle.setUploadLimit(uploadKiBps * 1024);
            alerts = new AlertListener() {
                @Override public int[] types() { return null; }
                @Override public void alert(Alert<?> alert) {
                    CompletableFuture<byte[]> future = pendingResume;
                    if (future == null) return;
                    try {
                        if (!(alert instanceof com.frostwire.jlibtorrent.alerts.TorrentAlert<?> torrentAlert)
                                || !hash.equals(torrentAlert.handle().infoHash().toString())) return;
                        if (alert instanceof SaveResumeDataAlert saved) {
                            byte[] data = Vectors.byte_vector2bytes(com.frostwire.jlibtorrent.swig.add_torrent_params
                                    .write_resume_data_buf(saved.params().swig()));
                            future.complete(data);
                        } else if (alert instanceof SaveResumeDataFailedAlert) {
                            future.completeExceptionally(new IllegalStateException("Torrent checkpoint unavailable"));
                        }
                    } catch (RuntimeException | LinkageError ex) { future.completeExceptionally(ex); }
                }
            };
            session.addListener(alerts);
            long lastCheckpoint = System.nanoTime();
            long lastDetails = 0;
            long recheckStart = System.nanoTime();
            boolean selectionApplied = false;
            boolean metadataCaptured = download.getTorrentMetadata() != null;
            while (!pause && !cancel) {
                TorrentStatus status = handle.status();
                if (status.errorCode().isError()) throw new IllegalStateException(status.errorCode().message());
                if (status.hasMetadata() && !metadataCaptured) {
                    TorrentInfo info = handle.torrentFile();
                    if (info != null && info.isValid()) {
                        captureMagnetMetadata(info);
                        metadataCaptured = true;
                    }
                }
                if (status.hasMetadata() && !selectionApplied && !download.isTorrentSelectionPending()) {
                    TorrentInfo info = handle.torrentFile();
                    if (info != null && info.isValid()) {
                        if (!download.getSelectedFiles().isEmpty()) {
                            var selected = new HashSet<>(download.getSelectedFiles());
                            Priority[] priorities = Priority.array(Priority.IGNORE, info.numFiles());
                            for (int index : selected) if (index >= 0 && index < priorities.length) priorities[index] = Priority.NORMAL;
                            handle.prioritizeFiles(priorities);
                        }
                        if (!recheck) {
                            handle.unsetFlags(libtorrent.getUpload_mode());
                            handle.resume();
                            if (wasSelectionPending && playback != null) {
                                playback.attach(download.getId(), handle, session, destination, download.getSelectedFiles());
                            }
                        }
                        selectionApplied = true;
                    }
                }
                boolean checking = status.state() == TorrentStatus.State.CHECKING_FILES
                        || status.state() == TorrentStatus.State.CHECKING_RESUME_DATA;
                boolean awaitingSelection = status.hasMetadata() && download.isTorrentSelectionPending() && !recheck;
                download.setStatus(awaitingSelection ? DownloadStatus.AWAITING_SELECTION : recheck || checking ? DownloadStatus.VERIFYING
                        : status.hasMetadata() ? DownloadStatus.DOWNLOADING : DownloadStatus.CONNECTING);
                download.setTorrentActivity(awaitingSelection ? "Choose files to download" : recheck || checking ? "Checking files"
                        : !status.hasMetadata() ? "Waiting for metadata"
                        : status.numPeers() == 0 && !status.isFinished() ? "Waiting for peers" : "Downloading");
                download.setTotalSize(status.hasMetadata() ? status.totalWanted() : -1);
                download.setDownloadedSize(status.totalWantedDone());
                download.setPeerCount(status.numPeers());
                download.setUploadRate(status.uploadPayloadRate());
                download.setTorrentRatio(uploadRatio(status));
                if ((awaitingSelection && download.getTorrentFiles().isEmpty())
                        || System.nanoTime() - lastDetails > TimeUnit.SECONDS.toNanos(2)) {
                    updateDetails(handle, status);
                    lastDetails = System.nanoTime();
                }
                download.setCurrentSpeedBytesPerSec(status.downloadPayloadRate());
                if (status.downloadPayloadRate() > 0 && status.totalWanted() > 0) {
                    download.setEstimatedRemainingSeconds(Math.max(0, status.totalWanted() - status.totalWantedDone())
                            / status.downloadPayloadRate());
                } else download.setEstimatedRemainingSeconds(-1);
                // Do not replace native rates with HTTP's rolling byte counter.
                listener.onPeriodicPersistenceRequested(download);
                if (awaitingSelection) { Thread.sleep(500); continue; }
                if (recheck) {
                    boolean scanFinished = status.state() == TorrentStatus.State.DOWNLOADING
                            || status.state() == TorrentStatus.State.FINISHED || status.state() == TorrentStatus.State.SEEDING;
                    if (scanFinished && status.hasMetadata() && selectionApplied
                            && System.nanoTime() - recheckStart > TimeUnit.SECONDS.toNanos(2)) {
                        checkpoint(handle);
                        finished = status.isFinished();
                        download.setVerificationMessage(finished ? "Torrent files verified by libtorrent."
                                : "Some pieces are missing or damaged. Resume to download them.");
                        download.setStatus(finished ? DownloadStatus.COMPLETED : DownloadStatus.PAUSED);
                        return;
                    }
                    Thread.sleep(500);
                    continue;
                }
                if (status.isFinished() && selectionApplied) {
                    checkpoint(handle);
                    finished = true;
                    download.setCompletedAtEpochMs(System.currentTimeMillis());
                    download.setVerificationMessage("Torrent pieces verified by libtorrent.");
                    TorrentSeedPolicy policy = new TorrentSeedPolicy(seedMinutes, seedRatio);
                    if (policy.enabled() && !pause && !cancel && (seedSlot = seedSlots.tryAcquire())) {
                        download.setStatus(DownloadStatus.SEEDING);
                        download.setTorrentActivity("Seeding");
                        listener.onDownloadUpdated(download);
                        long seedStart = System.nanoTime();
                        while (!pause && !cancel) {
                            TorrentStatus seeding = handle.status();
                            download.setTorrentRatio(uploadRatio(seeding));
                            if (policy.reached(System.nanoTime() - seedStart,
                                    Math.max(seeding.allTimeUpload(), seeding.totalPayloadUpload()), seeding.totalWanted())) break;
                            download.setUploadRate(seeding.uploadPayloadRate());
                            download.setPeerCount(seeding.numPeers());
                            Thread.sleep(500);
                        }
                        checkpoint(handle);
                    }
                    download.setStatus(DownloadStatus.COMPLETED);
                    return;
                }
                if (System.nanoTime() - lastCheckpoint > TimeUnit.SECONDS.toNanos(15)) {
                    checkpoint(handle);
                    lastCheckpoint = System.nanoTime();
                    listener.onPersistenceRequested(download);
                }
                Thread.sleep(500);
            }
            if (pause && handle != null) checkpoint(handle);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            pause = true;
        } catch (Exception | LinkageError ex) {
            if (!pause && !cancel) {
                download.setStatus(DownloadStatus.FAILED);
                download.setErrorMessage("Torrent error: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
            }
        } finally {
            if (recheck) download.setTorrentRecheck(false);
            download.setTorrentPeers(java.util.List.of());
            if (playback != null) playback.detach(download.getId(), finished);
            if (session != null) {
                try {
                    if (alerts != null) session.removeListener(alerts);
                    if (handle != null && handle.isValid()) session.remove(handle);
                } catch (RuntimeException | LinkageError ignored) { }
            }
            if (ownsSession) try { sessions.close(); } catch (RuntimeException | LinkageError ignored) { }
            if (seedSlot) seedSlots.release();
            if (finished) download.setStatus(DownloadStatus.COMPLETED);
            else if (cancel) download.setStatus(DownloadStatus.CANCELLED);
            else if (pause && download.getStatus() != DownloadStatus.COMPLETED) download.setStatus(DownloadStatus.PAUSED);
            download.setCurrentSpeedBytesPerSec(0);
            download.setUploadRate(0);
            download.setPeerCount(0);
            download.setEstimatedRemainingSeconds(-1);
            if (download.getStatus() == DownloadStatus.COMPLETED) download.setTorrentActivity("Complete");
            listener.onDownloadUpdated(download);
            listener.onPersistenceRequested(download);
            listener.onTaskFinished(this);
        }
    }

    private void captureMagnetMetadata(TorrentInfo info) {
        try {
            byte[] encoded = info.bencode();
            if (encoded != null && encoded.length > 0 && encoded.length <= TorrentSources.MAX_METADATA_BYTES) {
                download.setTorrentMetadata(Base64.getEncoder().encodeToString(encoded));
            }
        } catch (RuntimeException ignored) { }
        String infoName = info.name();
        String currentName = download.getFileName();
        if (infoName != null && !infoName.isBlank()
                && (currentName == null || currentName.isBlank()
                || "Magnet".equals(currentName) || "Torrent".equals(currentName) || "Media".equals(currentName))) {
            download.setFileName(infoName);
        }
        listener.onPersistenceRequested(download);
    }

    private static double uploadRatio(TorrentStatus status) {
        return status.totalWanted() > 0
                ? (double) Math.max(status.allTimeUpload(), status.totalPayloadUpload()) / status.totalWanted() : 0;
    }

    private void updateDetails(TorrentHandle handle, TorrentStatus status) {
        if (!status.hasMetadata()) return;
        TorrentInfo info = handle.torrentFile();
        if (info == null || !info.isValid()) return;
        long[] progress = handle.fileProgress(TorrentHandle.FileProgressFlags.PIECE_GRANULARITY);
        var selected = new HashSet<>(download.getSelectedFiles());
        var files = new java.util.ArrayList<TorrentFileProgress>();
        for (int i = 0; i < info.numFiles(); i++) {
            if (info.files().padFileAt(i)) continue;
            long size = info.files().fileSize(i);
            files.add(new TorrentFileProgress(i, info.files().filePath(i), size,
                    i < progress.length ? Math.min(size, progress[i]) : 0, selected.isEmpty() || selected.contains(i)));
        }
        download.setTorrentFiles(files);
        var peers = new java.util.ArrayList<TorrentPeer>();
        for (PeerInfo peer : handle.peerInfo()) {
            if (peers.size() >= 50) break;
            peers.add(new TorrentPeer(peer.client(), peer.progress(), peer.downSpeed(), peer.upSpeed()));
        }
        download.setTorrentPeers(peers);
    }

    private AddTorrentParams createParams(Path destination) {
        AddTorrentParams params = null;
        if (download.getTorrentResumeData() != null) {
            try {
                error_code error = new error_code();
                var nativeParams = com.frostwire.jlibtorrent.swig.add_torrent_params.read_resume_data(
                        Vectors.bytes2byte_vector(Base64.getDecoder().decode(download.getTorrentResumeData())), error);
                if (error.value() == 0) params = new AddTorrentParams(nativeParams);
            } catch (RuntimeException ignored) { }
        }
        if (params == null) {
            if (download.getTorrentMetadata() != null) {
                params = AddTorrentParams.createInstance();
                TorrentInfo info = new TorrentInfo(Base64.getDecoder().decode(download.getTorrentMetadata()));
                if (!info.isValid()) throw new IllegalArgumentException("Invalid torrent metadata.");
                params.torrentInfo(info);
                if (!download.getSelectedFiles().isEmpty()) {
                    Priority[] priorities = Priority.array(Priority.IGNORE, info.numFiles());
                    for (int index : download.getSelectedFiles())
                        if (index >= 0 && index < priorities.length) priorities[index] = Priority.NORMAL;
                    params.filePriorities(priorities);
                }
            } else params = AddTorrentParams.parseMagnetUri(download.getUrl());
        }
        params.savePath(destination.toString());
        return params;
    }

    private void checkpoint(TorrentHandle handle) {
        if (!handle.isValid()) return;
        CompletableFuture<byte[]> future = new CompletableFuture<>();
        pendingResume = future;
        try {
            handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE));
            byte[] bytes = future.get(5, TimeUnit.SECONDS);
            download.setTorrentResumeData(Base64.getEncoder().encodeToString(bytes));
        } catch (Exception ignored) {
            // Existing checkpoint remains usable; libtorrent can recheck files on recovery.
        } finally { pendingResume = null; }
    }
}
