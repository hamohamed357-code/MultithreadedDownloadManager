package com.downloader.progress;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Thread-safe rolling-window speed calculator that smooths download speed readings
 * using coalesced time buckets to minimize allocation overhead at high throughput.
 */
public class SpeedCalculator {

    private static final long DEFAULT_WINDOW_MS = 3000L;
    private static final long MIN_ELAPSED_MS = 250L;
    private static final long BUCKET_MS = 50L;

    private final long windowMs;
    private final Deque<Sample> samples = new ArrayDeque<>();
    private long windowBytes = 0L;
    private long trackingStartMs = 0L;

    public SpeedCalculator() {
        this(DEFAULT_WINDOW_MS);
    }

    public SpeedCalculator(long windowMs) {
        this.windowMs = Math.max(500L, windowMs);
    }

    public synchronized void recordBytes(long bytes) {
        if (bytes <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (trackingStartMs == 0L) {
            trackingStartMs = now;
        }
        Sample tail = samples.peekLast();
        if (tail != null && (now - tail.timestampMs) < BUCKET_MS) {
            tail.bytes += bytes;
        } else {
            samples.addLast(new Sample(now, bytes));
        }
        windowBytes += bytes;
        pruneExpired(now);
    }

    public synchronized double getSpeedBytesPerSecond() {
        long now = System.currentTimeMillis();
        pruneExpired(now);
        if (windowBytes <= 0L || samples.isEmpty()) {
            return 0.0;
        }
        long oldestTs = samples.peekFirst().timestampMs;
        long spanMs = Math.max(MIN_ELAPSED_MS, Math.min(windowMs, now - Math.min(oldestTs, trackingStartMs)));
        if (now - trackingStartMs < windowMs && now - trackingStartMs > MIN_ELAPSED_MS) {
            spanMs = now - trackingStartMs;
        } else if (now - oldestTs > MIN_ELAPSED_MS) {
            spanMs = now - oldestTs;
        }
        return (windowBytes * 1000.0) / Math.max(MIN_ELAPSED_MS, spanMs);
    }

    public synchronized void reset() {
        samples.clear();
        windowBytes = 0L;
        trackingStartMs = 0L;
    }

    private void pruneExpired(long now) {
        long cutoff = now - windowMs;
        while (!samples.isEmpty() && samples.peekFirst().timestampMs < cutoff) {
            Sample expired = samples.removeFirst();
            windowBytes -= expired.bytes;
        }
        if (windowBytes < 0L) {
            windowBytes = 0L;
        }
    }

    private static final class Sample {
        final long timestampMs;
        long bytes;

        Sample(long timestampMs, long bytes) {
            this.timestampMs = timestampMs;
            this.bytes = bytes;
        }
    }
}
