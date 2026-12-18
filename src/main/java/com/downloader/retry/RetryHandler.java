package com.downloader.retry;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;

/**
 * Handles retry eligibility and exponential backoff delays for failed segment downloads.
 */
public class RetryHandler {

    private static final long DEFAULT_BASE_DELAY_MS = 1000L;
    private static final long MAX_DELAY_MS = 30_000L;

    private final int maxRetries;
    private final long baseDelayMs;

    public RetryHandler(int maxRetries) {
        this(maxRetries, DEFAULT_BASE_DELAY_MS);
    }

    public RetryHandler(int maxRetries, long baseDelayMs) {
        this.maxRetries = Math.max(0, maxRetries);
        this.baseDelayMs = Math.max(10L, baseDelayMs);
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public long getBaseDelayMs() {
        return baseDelayMs;
    }

    /**
     * Determines if another retry should be attempted given the current retry count (0-based before increment).
     */
    public boolean canRetry(int currentRetryCount, Throwable error) {
        if (currentRetryCount >= maxRetries) {
            return false;
        }
        return isRetryableError(error);
    }

    /**
     * Determines if an HTTP status code represents a temporary/retryable error.
     */
    public boolean isRetryableHttpStatus(int statusCode) {
        return statusCode == 408
                || statusCode == 429
                || statusCode == 500
                || statusCode == 502
                || statusCode == 503
                || statusCode == 504;
    }

    /**
     * Determines if the thrown exception is transient and suitable for retry.
     */
    public boolean isRetryableError(Throwable error) {
        if (error == null) {
            return true;
        }
        if (error instanceof NonRetryableDownloadException) {
            return false;
        }
        if (error instanceof AccessDeniedException || error instanceof SecurityException) {
            return false;
        }
        if (error instanceof FileSystemException && !(error instanceof SocketTimeoutException)) {
            String msg = error.getMessage();
            if (msg != null && (msg.toLowerCase().contains("space") || msg.toLowerCase().contains("denied"))) {
                return false;
            }
        }
        if (error instanceof HttpStatusException statusEx) {
            return isRetryableHttpStatus(statusEx.getStatusCode());
        }
        if (error instanceof SocketTimeoutException
                || error instanceof HttpTimeoutException
                || error instanceof ConnectException
                || error instanceof EOFException) {
            return true;
        }
        if (error instanceof IOException) {
            String msg = error.getMessage();
            if (msg != null && msg.toLowerCase().contains("not enough space")) {
                return false;
            }
            return true;
        }
        return false;
    }

    /**
     * Computes exponential backoff delay in milliseconds for the given 1-based attempt number.
     */
    public long computeBackoffDelayMs(int attemptNumber) {
        int exponent = Math.max(0, attemptNumber - 1);
        long multiplier = 1L << Math.min(exponent, 10);
        long delay = baseDelayMs * multiplier;
        return Math.min(MAX_DELAY_MS, delay);
    }

    /**
     * Sleeps for the exponential backoff duration unless interrupted or cancelled.
     */
    public boolean waitBeforeRetry(int attemptNumber, CancellationCheck cancellationCheck) {
        long delayMs = computeBackoffDelayMs(attemptNumber);
        long deadline = System.currentTimeMillis() + delayMs;
        while (System.currentTimeMillis() < deadline) {
            if (cancellationCheck != null && cancellationCheck.isCancelledOrPaused()) {
                return false;
            }
            long remaining = deadline - System.currentTimeMillis();
            try {
                Thread.sleep(Math.min(100L, Math.max(1L, remaining)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return cancellationCheck == null || !cancellationCheck.isCancelledOrPaused();
    }

    @FunctionalInterface
    public interface CancellationCheck {
        boolean isCancelledOrPaused();
    }

    /**
     * Marker exception for permanent errors that should not be retried.
     */
    public static class NonRetryableDownloadException extends IOException {
        public NonRetryableDownloadException(String message) {
            super(message);
        }

        public NonRetryableDownloadException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Exception carrying an HTTP status code from a failed request.
     */
    public static class HttpStatusException extends IOException {
        private final int statusCode;

        public HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public int getStatusCode() {
            return statusCode;
        }
    }
}
