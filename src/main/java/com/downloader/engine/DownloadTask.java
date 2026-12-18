package com.downloader.engine;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import com.downloader.progress.ProgressTracker;
import com.downloader.retry.RetryHandler;
import com.downloader.util.AppLogger;
import com.downloader.verification.FileVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Coordinates the full lifecycle of a single Download: server probing, splitting,
 * sparse multi-GB file preparation, parallel/single-stream execution, non-blocking pause/cancel,
 * and SHA-256 verification.
 */
public class DownloadTask implements Runnable {

    private static final Logger LOG = AppLogger.getLogger(DownloadTask.class);
    private static final long PERIODIC_SAVE_INTERVAL_MS = 2000L;

    private final Download download;
    private final HttpDownloadClient httpClient;
    private final RetryHandler retryHandler;
    private final ProgressTracker progressTracker;
    private final FileVerifier fileVerifier;
    private final TaskListener listener;

    private volatile boolean pauseRequested = false;
    private volatile boolean cancelRequested = false;
    private final AtomicInteger activeWorkers = new AtomicInteger(0);
    private final AtomicLong lastPersistTimeMs = new AtomicLong(0L);
    private final Set<InputStream> activeStreams = ConcurrentHashMap.newKeySet();
    private final Set<CompletableFuture<?>> inFlightRequests = ConcurrentHashMap.newKeySet();
    private volatile FileChannel fileChannel;
    private volatile ExecutorService workerPool;

    public DownloadTask(Download download,
                        HttpDownloadClient httpClient,
                        RetryHandler retryHandler,
                        ProgressTracker progressTracker,
                        FileVerifier fileVerifier,
                        TaskListener listener) {
        this.download = download;
        this.httpClient = httpClient;
        this.retryHandler = retryHandler;
        this.progressTracker = progressTracker;
        this.fileVerifier = fileVerifier;
        this.listener = listener;
    }

    public Download getDownload() {
        return download;
    }

    /**
     * Non-blocking pause request safe to call directly from the Swing EDT.
     */
    public void requestPause() {
        pauseRequested = true;
        abortAsync();
    }

    /**
     * Non-blocking cancel request safe to call directly from the Swing EDT.
     */
    public void requestCancel() {
        cancelRequested = true;
        abortAsync();
    }

    public boolean isPauseRequested() {
        return pauseRequested;
    }

    public boolean isCancelRequested() {
        return cancelRequested;
    }

    public boolean isPausedOrCancelled() {
        return pauseRequested || cancelRequested;
    }

    void incrementActiveWorkers() {
        int count = activeWorkers.incrementAndGet();
        download.setActiveThreadCount(count);
        notifyStateChanged();
    }

    void decrementActiveWorkers() {
        int count = Math.max(0, activeWorkers.decrementAndGet());
        download.setActiveThreadCount(count);
        notifyStateChanged();
    }

    void registerActiveStream(InputStream stream) {
        if (stream != null) {
            activeStreams.add(stream);
            if (isPausedOrCancelled()) {
                closeStreamQuietly(stream);
            }
        }
    }

    void unregisterActiveStream(InputStream stream) {
        if (stream != null) {
            activeStreams.remove(stream);
        }
    }

    void registerInFlightRequest(CompletableFuture<?> future) {
        if (future != null) {
            inFlightRequests.add(future);
            if (isPausedOrCancelled()) {
                future.cancel(true);
            }
        }
    }

    void unregisterInFlightRequest(CompletableFuture<?> future) {
        if (future != null) {
            inFlightRequests.remove(future);
        }
    }

    void onWorkerStreaming() {
        if (!isPausedOrCancelled() && download.getStatus() != DownloadStatus.DOWNLOADING) {
            download.setStatus(DownloadStatus.DOWNLOADING);
            notifyStateChanged();
        }
    }

    void onSegmentCompleted(DownloadSegment segment) {
        download.recalculateDownloadedSize();
        notifyPersistRequired();
    }

    void maybePeriodicPersist() {
        long now = System.currentTimeMillis();
        long prev = lastPersistTimeMs.get();
        if (now - prev >= PERIODIC_SAVE_INTERVAL_MS && lastPersistTimeMs.compareAndSet(prev, now)) {
            notifyPeriodicPersist();
        }
    }

    void notifyStateChanged() {
        if (listener != null) {
            listener.onDownloadUpdated(download);
        }
    }

    private void notifyPersistRequired() {
        if (listener != null) {
            listener.onPersistenceRequested(download);
        }
    }

    private void notifyPeriodicPersist() {
        if (listener != null) {
            listener.onPeriodicPersistenceRequested(download);
        }
    }

    void writeBytes(ByteBuffer buffer, long position) throws IOException {
        FileChannel channel = this.fileChannel;
        if (channel == null || !channel.isOpen()) {
            throw new IOException("Destination file channel is closed.");
        }
        long offset = position;
        while (buffer.hasRemaining()) {
            int written = channel.write(buffer, offset);
            offset += written;
        }
    }

    private void abortAsync() {
        for (CompletableFuture<?> future : inFlightRequests) {
            future.cancel(true);
        }
        ExecutorService pool = workerPool;
        if (pool != null) {
            pool.shutdownNow();
        }
        CompletableFuture.runAsync(() -> {
            for (InputStream stream : activeStreams) {
                closeStreamQuietly(stream);
            }
            activeStreams.clear();
            closeChannelQuietly(false);
        });
    }

    @Override
    public void run() {
        try {
            progressTracker.registerDownload(download);
            download.setErrorMessage(null);
            download.setStatus(DownloadStatus.CONNECTING);
            notifyStateChanged();

            if (isPausedOrCancelled()) {
                handlePauseOrCancelExit();
                return;
            }

            if (!prepareOrValidateDownload()) {
                return;
            }

            if (isPausedOrCancelled()) {
                handlePauseOrCancelExit();
                return;
            }

            Path tempPath = Paths.get(download.getTempFilePath());
            Path targetPath = Paths.get(download.getTargetFilePath());
            Path destDir = targetPath.getParent();
            if (destDir != null) {
                Files.createDirectories(destDir);
            }

            if (!checkDiskSpace(destDir)) {
                return;
            }

            if (download.getTotalSize() == 0L) {
                Files.deleteIfExists(tempPath);
                Files.createFile(tempPath);
                for (DownloadSegment seg : download.getSegments()) {
                    seg.setDownloadedBytes(0L);
                    seg.setStatus(SegmentStatus.COMPLETED);
                }
                finalizeAndVerify(tempPath, targetPath);
                return;
            }

            boolean completed = executeDownloadWithFallback(tempPath);
            if (completed && !isPausedOrCancelled()) {
                finalizeAndVerify(tempPath, targetPath);
            }
        } catch (Exception ex) {
            if (isPausedOrCancelled()) {
                handlePauseOrCancelExit();
            } else {
                LOG.log(Level.SEVERE, "Unexpected error during download " + download.getId(), ex);
                failDownload("Download error: " + safeMessage(ex));
            }
        } finally {
            closeChannelQuietly(false);
            download.setActiveThreadCount(0);
            progressTracker.resetSpeed(download);
            notifyStateChanged();
            notifyPersistRequired();
            if (listener != null) {
                listener.onTaskFinished(this);
            }
        }
    }

    private boolean prepareOrValidateDownload() throws IOException {
        boolean hasExistingSegments = download.getSegments() != null && !download.getSegments().isEmpty();
        Path tempPath = Paths.get(download.getTempFilePath());

        if (!hasExistingSegments) {
            HttpDownloadClient.ProbeResult probe = httpClient.probe(download.getUrl(), this::registerInFlightRequest);
            if (isPausedOrCancelled()) {
                handlePauseOrCancelExit();
                return false;
            }
            if (!probe.isAccessible()) {
                failDownload(probe.getErrorMessage());
                return false;
            }
            applyProbeMetadata(probe);
            List<DownloadSegment> segments = DownloadSplitter.split(
                    download.getTotalSize(), download.getThreadCount(), download.isRangeSupported());
            download.setSegments(segments);
            download.recalculateDownloadedSize();
            notifyPersistRequired();
            return true;
        }

        HttpDownloadClient.ResumeValidationResult validation =
                httpClient.validateForResume(download, this::registerInFlightRequest);
        if (isPausedOrCancelled()) {
            handlePauseOrCancelExit();
            return false;
        }

        switch (validation.getCompatibility()) {
            case UNREACHABLE:
                failDownload("Cannot resume download: " + validation.getMessage());
                return false;

            case RESOURCE_CHANGED:
                LOG.warning("Remote resource changed for " + download.getFileName() + ": "
                        + validation.getMessage() + ". Restarting download cleanly.");
                Files.deleteIfExists(tempPath);
                applyProbeMetadata(validation.getProbeResult());
                download.setSegments(DownloadSplitter.split(
                        download.getTotalSize(), download.getThreadCount(), download.isRangeSupported()));
                download.recalculateDownloadedSize();
                download.setErrorMessage("Remote file changed; restarted from beginning.");
                notifyPersistRequired();
                return true;

            case COMPATIBLE:
            default:
                HttpDownloadClient.ProbeResult probe = validation.getProbeResult();
                if (!Files.exists(tempPath) || !download.isRangeSupported() || !probe.isRangeSupported()) {
                    Files.deleteIfExists(tempPath);
                    applyProbeMetadata(probe);
                    download.setSegments(DownloadSplitter.split(
                            download.getTotalSize(), download.getThreadCount(), download.isRangeSupported()));
                    download.recalculateDownloadedSize();
                    notifyPersistRequired();
                } else {
                    for (DownloadSegment seg : download.getSegments()) {
                        seg.setRetryCount(0);
                        if (!seg.isComplete()) {
                            seg.setStatus(SegmentStatus.PENDING);
                        } else {
                            seg.setStatus(SegmentStatus.COMPLETED);
                        }
                    }
                    download.recalculateDownloadedSize();
                    notifyPersistRequired();
                }
                return true;
        }
    }

    private void applyProbeMetadata(HttpDownloadClient.ProbeResult probe) {
        download.setTotalSize(probe.getContentLength());
        download.setRangeSupported(probe.isRangeSupported());
        download.seteTag(probe.getETag());
        download.setLastModified(probe.getLastModified());
    }

    private boolean checkDiskSpace(Path destDir) {
        long totalSize = download.getTotalSize();
        if (totalSize <= 0 || destDir == null) {
            return true;
        }
        try {
            FileStore store = Files.getFileStore(destDir);
            long usable = store.getUsableSpace();
            long needed = Math.max(0L, totalSize - download.getDownloadedSize());
            if (usable < needed) {
                failDownload("Insufficient disk space in " + destDir + ".");
                return false;
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "Could not verify disk space for " + destDir, e);
        }
        return true;
    }

    private boolean executeDownloadWithFallback(Path tempPath) throws IOException {
        boolean firstAttempt = true;
        while (!isPausedOrCancelled()) {
            openAndPrepareSparseFile(tempPath);

            List<DownloadSegment> pendingSegments = new ArrayList<>();
            for (DownloadSegment seg : download.getSegments()) {
                if (!seg.isComplete()) {
                    pendingSegments.add(seg);
                }
            }

            if (pendingSegments.isEmpty()) {
                return true;
            }

            download.setStatus(DownloadStatus.DOWNLOADING);
            notifyStateChanged();
            notifyPersistRequired();

            int poolSize = Math.max(1, pendingSegments.size());
            ExecutorService pool = Executors.newFixedThreadPool(poolSize);
            this.workerPool = pool;

            List<Future<DownloadWorker.WorkerResult>> futures = new ArrayList<>(pendingSegments.size());
            for (DownloadSegment seg : pendingSegments) {
                DownloadWorker worker = new DownloadWorker(
                        this, download, seg, httpClient, retryHandler, progressTracker);
                futures.add(pool.submit(worker));
            }

            boolean needFallbackToSingleStream = false;
            String failureMessage = null;

            for (Future<DownloadWorker.WorkerResult> future : futures) {
                try {
                    DownloadWorker.WorkerResult result = future.get();
                    switch (result.getOutcome()) {
                        case RANGE_UNSUPPORTED:
                            needFallbackToSingleStream = true;
                            break;
                        case FAILED:
                            if (failureMessage == null) {
                                failureMessage = result.getMessage();
                            }
                            break;
                        case PAUSED:
                        case CANCELLED:
                        case COMPLETED:
                        default:
                            break;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (!isPausedOrCancelled()) {
                        failureMessage = "Download interrupted.";
                    }
                } catch (ExecutionException e) {
                    if (failureMessage == null) {
                        failureMessage = "Worker execution error: " + safeMessage(e.getCause());
                    }
                }
            }

            pool.shutdownNow();
            this.workerPool = null;
            closeChannelQuietly(false);

            if (isPausedOrCancelled()) {
                handlePauseOrCancelExit();
                return false;
            }

            if (needFallbackToSingleStream && firstAttempt) {
                firstAttempt = false;
                LOG.info("Falling back to single-stream download for " + download.getFileName());
                Files.deleteIfExists(tempPath);
                download.setRangeSupported(false);
                download.setSegments(DownloadSplitter.split(download.getTotalSize(), 1, false));
                download.setDownloadedSize(0L);
                progressTracker.resetSpeed(download);
                notifyPersistRequired();
                continue;
            }

            if (needFallbackToSingleStream) {
                failDownload("Server failed to serve valid byte ranges or single stream.");
                return false;
            }

            if (failureMessage != null) {
                failDownload(failureMessage);
                return false;
            }

            return true;
        }

        handlePauseOrCancelExit();
        return false;
    }

    /**
     * Opens the .part file as a sparse FileChannel when freshly created so multi-GB offsets
     * (e.g. 18 GB downloads on Windows NTFS) never cause synchronous multi-GB disk zero-filling stalls.
     */
    private void openAndPrepareSparseFile(Path tempPath) throws IOException {
        closeChannelQuietly(false);
        boolean isFresh = !Files.exists(tempPath) || download.getDownloadedSize() == 0L;
        if (isFresh) {
            Files.deleteIfExists(tempPath);
            try {
                this.fileChannel = FileChannel.open(
                        tempPath,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.READ,
                        StandardOpenOption.WRITE,
                        StandardOpenOption.SPARSE
                );
                return;
            } catch (UnsupportedOperationException | IOException sparseEx) {
                LOG.log(Level.FINE, "Sparse file flag unavailable, falling back to standard FileChannel", sparseEx);
            }
        }
        this.fileChannel = FileChannel.open(
                tempPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE
        );
    }

    private void finalizeAndVerify(Path tempPath, Path targetPath) {
        closeChannelQuietly(true);
        download.setStatus(DownloadStatus.VERIFYING);
        download.setActiveThreadCount(0);
        progressTracker.resetSpeed(download);
        notifyStateChanged();

        download.recalculateDownloadedSize();
        FileVerifier.VerificationResult result = fileVerifier.verify(download, tempPath);
        if (!result.isValid()) {
            failDownload("Verification failed: " + result.getMessage());
            return;
        }

        try {
            Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            failDownload("Failed to finalize downloaded file: " + safeMessage(e));
            return;
        }

        download.setSha256Checksum(result.getSha256());
        download.setVerificationMessage(result.getMessage());
        download.setCompletedAtEpochMs(System.currentTimeMillis());
        download.setErrorMessage(null);
        download.setStatus(DownloadStatus.COMPLETED);
        notifyStateChanged();
        notifyPersistRequired();
        LOG.info("Completed and verified download: " + download.getFileName() + " (" + result.getMessage() + ")");
    }

    private void handlePauseOrCancelExit() {
        closeChannelQuietly(false);
        if (cancelRequested) {
            download.setStatus(DownloadStatus.CANCELLED);
            download.setActiveThreadCount(0);
            progressTracker.resetSpeed(download);
            try {
                Files.deleteIfExists(Paths.get(download.getTempFilePath()));
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Could not delete partial file on cancel", e);
            }
        } else if (pauseRequested) {
            for (DownloadSegment seg : download.getSegments()) {
                if (!seg.isComplete() && seg.getStatus() == SegmentStatus.DOWNLOADING) {
                    seg.setStatus(SegmentStatus.PAUSED);
                }
            }
            download.recalculateDownloadedSize();
            download.setStatus(DownloadStatus.PAUSED);
            download.setActiveThreadCount(0);
            progressTracker.resetSpeed(download);
        }
        notifyStateChanged();
        notifyPersistRequired();
    }

    private void failDownload(String message) {
        closeChannelQuietly(false);
        download.setStatus(DownloadStatus.FAILED);
        download.setErrorMessage(message);
        download.setActiveThreadCount(0);
        progressTracker.resetSpeed(download);
        notifyStateChanged();
        notifyPersistRequired();
    }

    private void closeChannelQuietly(boolean forceFlush) {
        FileChannel ch = this.fileChannel;
        this.fileChannel = null;
        if (ch != null) {
            try {
                if (forceFlush && ch.isOpen()) {
                    ch.force(false);
                }
            } catch (IOException ignored) {
            }
            try {
                ch.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void closeStreamQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
        }
    }

    private static String safeMessage(Throwable t) {
        if (t == null) {
            return "Unknown error";
        }
        String msg = t.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : t.getClass().getSimpleName();
    }

    public interface TaskListener {
        void onDownloadUpdated(Download download);

        void onPersistenceRequested(Download download);

        void onPeriodicPersistenceRequested(Download download);

        void onTaskFinished(DownloadTask task);
    }
}
