package com.downloader.engine.ftp;

import com.downloader.engine.*;
import com.downloader.model.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPReply;
import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Single-stream anonymous FTP transfer with optional server-supported restart. */
public final class FtpDownloadTask implements ManagedDownloadTask {
    private final Download download;
    private final TaskListener listener;
    private final ProgressTracker progress;
    private final FileVerifier verifier;
    private final DiskSpaceBudget disk;
    private final BandwidthLimiter bandwidth;
    private final BandwidthLimiter localBandwidth;
    private int localLimit;
    private volatile boolean pause, cancel;
    private volatile InputStream activeInput;

    public FtpDownloadTask(Download download, TaskListener listener, ProgressTracker progress,
            FileVerifier verifier, DiskSpaceBudget disk, BandwidthLimiter bandwidth) {
        this.download = download; this.listener = listener; this.progress = progress;
        this.verifier = verifier; this.disk = disk; this.bandwidth = bandwidth;
        this.localLimit = download.getDownloadLimitKiBps();
        this.localBandwidth = new BandwidthLimiter(localLimit);
    }
    @Override public Download getDownload() { return download; }
    private boolean stopped() { return pause || cancel; }
    private void interruptRead() {
        InputStream input = activeInput;
        if (input != null) CompletableFuture.runAsync(() -> { try { input.close(); } catch (IOException ignored) {} });
    }
    @Override public void requestPause() { pause = true; interruptRead(); }
    @Override public void requestCancel() { cancel = true; interruptRead(); }
    private void changed() { if (listener != null) listener.onDownloadUpdated(download); }
    private void persist() { if (listener != null) listener.onPersistenceRequested(download); }

    @Override public void run() {
        FTPClient client = new FTPClient();
        DiskSpaceBudget.Reservation reservation = null;
        Path partial = Paths.get(download.getTempFilePath());
        try {
            progress.registerDownload(download);
            download.setErrorMessage(null);
            download.setStatus(DownloadStatus.CONNECTING); changed();
            FtpSource source = FtpSource.parse(download.getUrl());
            client.setConnectTimeout(10000);
            client.setDefaultTimeout(15000);
            client.setDataTimeout(Duration.ofSeconds(15));
            client.connect(source.host(), source.port());
            if (!FTPReply.isPositiveCompletion(client.getReplyCode()) || !client.login("anonymous", "anonymous@"))
                throw new IOException("Anonymous FTP login was not accepted.");
            if (!client.setFileType(FTP.BINARY_FILE_TYPE)) throw new IOException("Could not select binary transfer mode.");
            client.enterLocalPassiveMode();
            long size = -1;
            String sizeReply = client.getSize(source.path());
            if (sizeReply != null) {
                try { size = Long.parseLong(sizeReply.trim()); } catch (NumberFormatException ignored) {}
            }
            String modified = client.getModificationTime(source.path());
            long offset = download.getDownloadedSize();
            if (offset > 0) {
                if (!Files.isRegularFile(partial) || Files.size(partial) != offset || size < 0
                        || size != download.getTotalSize() || modified == null
                        || !modified.equals(download.getLastModified()))
                    throw new IOException("FTP file changed or cannot be safely resumed. Keep the partial file or remove and add the download again.");
            }
            if (stopped()) return;
            reservation = disk.reserve(partial.getParent(), size < 0 ? -1 : Math.max(0, size - offset));
            client.setRestartOffset(offset);
            try (InputStream in = client.retrieveFileStream(source.path())) {
                if (in == null) throw new IOException("FTP server could not open the file or resume at the saved position.");
                activeInput = in;
                DownloadSegment segment = new DownloadSegment(0, 0, size > 0 ? size - 1 : -1);
                segment.setDownloadedBytes(offset); segment.setStatus(SegmentStatus.DOWNLOADING);
                download.setSegments(List.of(segment)); download.setTotalSize(size);
                download.setLastModified(modified); download.setRangeSupported(false);
                download.setStatus(DownloadStatus.DOWNLOADING); download.setActiveThreadCount(1); changed(); persist();
                try (OutputStream out = Files.newOutputStream(partial, StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE, offset > 0 ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
                    byte[] buffer = new byte[16384];
                    long lastSave = System.currentTimeMillis();
                    int read;
                    while (!stopped() && (read = in.read(buffer)) != -1) {
                        int limit = download.getDownloadLimitKiBps();
                        if (limit != localLimit) { localLimit = limit; localBandwidth.setKiBPerSecond(limit); }
                        if (!localBandwidth.await(read, this::stopped)) break;
                        if (!bandwidth.await(read, this::stopped)) break;
                        if (size >= 0 && read > size - segment.getDownloadedBytes())
                            throw new IOException("FTP file exceeded its reported size.");
                        out.write(buffer, 0, read);
                        segment.addDownloadedBytes(read); progress.onBytesDownloaded(download, read); reservation.written(read);
                        if (System.currentTimeMillis() - lastSave >= 2000) {
                            if (listener != null) listener.onPeriodicPersistenceRequested(download);
                            lastSave = System.currentTimeMillis();
                        }
                    }
                }
                if (stopped()) return;
                if (size >= 0 && segment.getDownloadedBytes() != size) throw new IOException("FTP transfer ended before the reported size.");
                if (size < 0) download.setTotalSize(segment.getDownloadedBytes());
                if (segment.getDownloadedBytes() > 0) segment.setEndByte(segment.getDownloadedBytes() - 1);
                segment.setStatus(SegmentStatus.COMPLETED);
            } finally { activeInput = null; }
            if (!client.completePendingCommand()) throw new IOException("FTP server did not confirm transfer completion.");
            if (stopped()) return;
            download.setStatus(DownloadStatus.VERIFYING); changed();
            var result = verifier.verify(download, partial);
            if (!result.isValid()) throw new IOException(result.getMessage());
            if (stopped()) return;
            Files.move(partial, Paths.get(download.getTargetFilePath()));
            download.setSha256Checksum(result.getSha256()); download.setVerificationMessage(result.getMessage());
            download.setCompletedAtEpochMs(System.currentTimeMillis()); download.setStatus(DownloadStatus.COMPLETED);
        } catch (Exception ex) {
            if (!stopped()) {
                download.setStatus(DownloadStatus.FAILED);
                download.setErrorMessage(ex.getMessage() == null ? "FTP transfer failed." : ex.getMessage());
            }
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            try { if (client.isConnected()) client.disconnect(); } catch (IOException ignored) {}
            if (reservation != null) reservation.close();
            if (cancel || pause) {
                download.setStatus(cancel ? DownloadStatus.CANCELLED : DownloadStatus.PAUSED);
                if (pause && !cancel) for (var segment : download.getSegments())
                    if (segment.getStatus() == SegmentStatus.DOWNLOADING) segment.setStatus(SegmentStatus.PAUSED);
                if (cancel) {
                    try { Files.deleteIfExists(partial); } catch (IOException ignored) {}
                }
            }
            download.setActiveThreadCount(0); progress.resetSpeed(download); changed(); persist();
            if (listener != null) listener.onTaskFinished(this);
        }
    }
}
