package com.downloader.engine;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import com.downloader.progress.ProgressTracker;
import com.downloader.retry.RetryHandler;
import com.downloader.util.AppLogger;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Worker responsible for downloading a single byte-range segment (or single-stream fallback)
 * with zero-allocation buffer reuse, retry handling, and instant pause/cancel responsiveness.
 */
public class DownloadWorker implements Callable<DownloadWorker.WorkerResult> {

    private static final Logger LOG = AppLogger.getLogger(DownloadWorker.class);
    private static final int BUFFER_SIZE = 64 * 1024;

    private final DownloadTask task;
    private final Download download;
    private final DownloadSegment segment;
    private final HttpDownloadClient httpClient;
    private final RetryHandler retryHandler;
    private final ProgressTracker progressTracker;

    public DownloadWorker(DownloadTask task,
                          Download download,
                          DownloadSegment segment,
                          HttpDownloadClient httpClient,
                          RetryHandler retryHandler,
                          ProgressTracker progressTracker) {
        this.task = task;
        this.download = download;
        this.segment = segment;
        this.httpClient = httpClient;
        this.retryHandler = retryHandler;
        this.progressTracker = progressTracker;
    }

    @Override
    public WorkerResult call() {
        if (segment.isComplete()) {
            segment.setStatus(SegmentStatus.COMPLETED);
            return WorkerResult.completed();
        }
        if (task.isPausedOrCancelled()) {
            return task.isPauseRequested() ? WorkerResult.paused() : WorkerResult.cancelled();
        }

        task.incrementActiveWorkers();
        byte[] buffer = new byte[BUFFER_SIZE];
        ByteBuffer reusableByteBuffer = ByteBuffer.wrap(buffer);
        var triedSources = new java.util.HashSet<String>();

        try {
            while (!task.isPausedOrCancelled()) {
                long requestStart = segment.getCurrentStartByte();
                long requestEnd = segment.getEndByte();

                if (requestEnd >= 0 && requestStart > requestEnd) {
                    segment.setStatus(SegmentStatus.COMPLETED);
                    task.onSegmentCompleted(segment);
                    return WorkerResult.completed();
                }

                InputStream stream = null;
                ConnectionBudget.Lease lease = null;
                CompletableFuture<?> currentRequest = null;
                final CompletableFuture<?>[] captured = new CompletableFuture<?>[1];
                String source = download.isRangeSupported()
                        ? task.getMirrorSources().choose(segment.getIndex(), triedSources) : download.getUrl();
                if (source == null) return WorkerResult.failed("No compatible source remains.", null);
                try {
                    lease = task.getConnectionBudget().acquire(source, task::isPausedOrCancelled);
                    boolean usingRange = download.isRangeSupported();
                    HttpResponse<InputStream> response;
                    if (usingRange) {
                        response = httpClient.openRangeStream(
                                source, requestStart, requestEnd, download.getTotalSize(),
                                future -> {
                                    captured[0] = future;
                                    task.registerInFlightRequest(future);
                                });
                    } else {
                        if (segment.getDownloadedBytes() > 0) {
                            segment.setDownloadedBytes(0L);
                            download.recalculateDownloadedSize();
                        }
                        response = httpClient.openFullStream(
                                download.getUrl(),
                                future -> {
                                    captured[0] = future;
                                    task.registerInFlightRequest(future);
                                });
                    }
                    currentRequest = captured[0];
                    if (currentRequest != null) {
                        task.unregisterInFlightRequest(currentRequest);
                    }

                    stream = response.body();
                    task.registerActiveStream(stream);
                    segment.setStatus(SegmentStatus.DOWNLOADING);
                    task.onWorkerStreaming();

                    while (!task.isPausedOrCancelled()) {
                        long remaining = segment.getRemainingBytes();
                        if (requestEnd >= 0 && remaining == 0L) {
                            break;
                        }

                        int maxToRead = (requestEnd >= 0 && remaining < buffer.length)
                                ? (int) remaining
                                : buffer.length;
                        int bytesRead = stream.read(buffer, 0, maxToRead);
                        if (bytesRead == -1) {
                            break;
                        }

                        if (task.isPausedOrCancelled()) {
                            break;
                        }
                        if (!task.awaitBandwidth(bytesRead)) break;

                        synchronized (segment) {
                            // A tail may have been reassigned while the network read was in progress.
                            long nowRemaining = segment.getRemainingBytes();
                            int accepted = nowRemaining < 0 ? bytesRead : (int) Math.min(bytesRead, nowRemaining);
                            if (accepted == 0) break;
                            long writeOffset = segment.getCurrentStartByte();
                            reusableByteBuffer.position(0);
                            reusableByteBuffer.limit(accepted);
                            task.writeBytes(reusableByteBuffer, writeOffset);
                            segment.addDownloadedBytes(accepted);
                            progressTracker.onBytesDownloaded(download, accepted);
                        }
                        task.maybePeriodicPersist();
                    }

                    if (task.isPauseRequested()) {
                        if (!segment.isComplete()) {
                            segment.setStatus(SegmentStatus.PAUSED);
                        } else {
                            segment.setStatus(SegmentStatus.COMPLETED);
                        }
                        return WorkerResult.paused();
                    }

                    if (task.isCancelRequested()) {
                        return WorkerResult.cancelled();
                    }

                    if (requestEnd >= 0) {
                        long remainingAfterLoop = segment.getRemainingBytes();
                        if (remainingAfterLoop > 0L) {
                            throw new EOFException("Stream ended with " + remainingAfterLoop
                                    + " bytes remaining in segment " + segment.getIndex());
                        }
                    } else {
                        long actualSize = segment.getDownloadedBytes();
                        download.setTotalSize(actualSize);
                    }

                    segment.setStatus(SegmentStatus.COMPLETED);
                    task.onSegmentCompleted(segment);
                    return WorkerResult.completed();

                } catch (HttpDownloadClient.RangeNotSupportedException rangeEx) {
                    if (task.isPauseRequested()) {
                        segment.setStatus(SegmentStatus.PAUSED);
                        return WorkerResult.paused();
                    }
                    if (task.isCancelRequested()) {
                        return WorkerResult.cancelled();
                    }
                    task.getMirrorSources().disable(source);
                    triedSources.add(source);
                    if (task.getMirrorSources().choose(segment.getIndex(), triedSources) != null) continue;
                    LOG.log(Level.WARNING, "Server failed range validation for segment "
                            + segment.getIndex() + ": " + rangeEx.getMessage());
                    return WorkerResult.rangeUnsupported(rangeEx.getMessage());

                } catch (Exception ex) {
                    if (stream != null) {
                        task.unregisterActiveStream(stream);
                        try { stream.close(); } catch (IOException ignored) { }
                        stream = null;
                    }
                    if (lease != null) { lease.close(); lease = null; }
                    if (task.isPauseRequested()) {
                        if (!segment.isComplete()) {
                            segment.setStatus(SegmentStatus.PAUSED);
                        }
                        return WorkerResult.paused();
                    }
                    if (task.isCancelRequested()) {
                        return WorkerResult.cancelled();
                    }

                    if (download.isRangeSupported() && ex instanceof IOException
                            && !(ex instanceof java.nio.file.FileSystemException)) {
                        triedSources.add(source);
                        if (task.getMirrorSources().choose(segment.getIndex(), triedSources) != null) continue;
                        triedSources.clear();
                    }

                    int currentRetries = segment.getRetryCount();
                    if (!retryHandler.canRetry(currentRetries, ex)) {
                        segment.setStatus(SegmentStatus.FAILED);
                        return WorkerResult.failed("Segment " + segment.getIndex() + " failed: " + friendlyError(ex), ex);
                    }

                    int attempt = segment.incrementRetryCount();
                    LOG.log(Level.WARNING, "Segment " + segment.getIndex() + " failed (attempt "
                            + attempt + "/" + retryHandler.getMaxRetries() + "): " + ex.getMessage());
                    download.setStatus(DownloadStatus.RETRYING);
                    task.notifyStateChanged();

                    boolean waitCompleted = retryHandler.waitBeforeRetry(attempt, task::isPausedOrCancelled);
                    if (!waitCompleted) {
                        if (task.isPauseRequested()) {
                            segment.setStatus(SegmentStatus.PAUSED);
                            return WorkerResult.paused();
                        }
                        return WorkerResult.cancelled();
                    }
                } finally {
                    if (captured[0] != null) task.unregisterInFlightRequest(captured[0]);
                    if (currentRequest != null) {
                        task.unregisterInFlightRequest(currentRequest);
                    }
                    if (stream != null) {
                        task.unregisterActiveStream(stream);
                        try {
                            stream.close();
                        } catch (IOException ignored) {
                        }
                    }
                    if (lease != null) lease.close();
                }
            }
            return task.isPauseRequested() ? WorkerResult.paused() : WorkerResult.cancelled();
        } finally {
            task.decrementActiveWorkers();
        }
    }

    private static String friendlyError(Exception ex) {
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return msg;
    }

    public enum Outcome {
        COMPLETED,
        PAUSED,
        CANCELLED,
        RANGE_UNSUPPORTED,
        FAILED
    }

    public static final class WorkerResult {
        private final Outcome outcome;
        private final String message;
        private final Throwable error;

        private WorkerResult(Outcome outcome, String message, Throwable error) {
            this.outcome = outcome;
            this.message = message;
            this.error = error;
        }

        public static WorkerResult completed() {
            return new WorkerResult(Outcome.COMPLETED, null, null);
        }

        public static WorkerResult paused() {
            return new WorkerResult(Outcome.PAUSED, null, null);
        }

        public static WorkerResult cancelled() {
            return new WorkerResult(Outcome.CANCELLED, null, null);
        }

        public static WorkerResult rangeUnsupported(String reason) {
            return new WorkerResult(Outcome.RANGE_UNSUPPORTED, reason, null);
        }

        public static WorkerResult failed(String message, Throwable error) {
            return new WorkerResult(Outcome.FAILED, message, error);
        }

        public Outcome getOutcome() {
            return outcome;
        }

        public String getMessage() {
            return message;
        }

        public Throwable getError() {
            return error;
        }
    }
}
