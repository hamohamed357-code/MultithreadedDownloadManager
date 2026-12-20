package com.downloader.engine;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Shared token bucket for HTTP streams. A zero rate means unlimited. */
public final class BandwidthLimiter {
    private double rate;
    private double tokens;
    private long lastRefill;

    public BandwidthLimiter(int kibPerSecond) { setKiBPerSecond(kibPerSecond); }

    public synchronized void setKiBPerSecond(int value) {
        rate = Math.max(0, value) * 1024.0;
        tokens = Math.min(65536, rate);
        lastRefill = System.nanoTime();
    }

    public boolean await(int bytes, BooleanSupplier stopped) throws InterruptedException {
        while (!stopped.getAsBoolean()) {
            synchronized (this) {
                if (rate == 0) return true;
                long now = System.nanoTime();
                tokens = Math.min(Math.max(65536, rate), tokens + (now - lastRefill) * rate / 1_000_000_000.0);
                lastRefill = now;
                if (tokens >= bytes) { tokens -= bytes; return true; }
            }
            TimeUnit.MILLISECONDS.sleep(25);
        }
        return false;
    }
}
