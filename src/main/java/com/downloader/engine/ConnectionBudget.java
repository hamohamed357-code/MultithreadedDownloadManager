package com.downloader.engine;

import java.net.URI;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Bounds active HTTP streams across downloads and hosts. */
public final class ConnectionBudget {
    private final AdjustableSemaphore global;
    private volatile int perHost;
    private volatile int globalLimit;
    private final ConcurrentHashMap<String, AdjustableSemaphore> hosts = new ConcurrentHashMap<>();

    private static final class AdjustableSemaphore extends Semaphore {
        private int limit;
        AdjustableSemaphore(int limit) { super(limit, true); this.limit = limit; }
        synchronized void resize(int value) {
            int delta = value - limit;
            if (delta > 0) release(delta); else if (delta < 0) reducePermits(-delta);
            limit = value;
        }
    }

    public ConnectionBudget(int global, int perHost) {
        if (global < 1 || perHost < 1) throw new IllegalArgumentException("Positive limits required");
        this.global = new AdjustableSemaphore(global);
        this.globalLimit = global;
        this.perHost = perHost;
    }

    public synchronized void setLimits(int globalLimit, int hostLimit) {
        if (globalLimit < 1 || hostLimit < 1) throw new IllegalArgumentException("Positive limits required");
        global.resize(globalLimit); this.globalLimit = globalLimit; perHost = hostLimit;
        hosts.values().forEach(host -> host.resize(hostLimit));
    }
    public int perHostLimit() { return perHost; }
    public int globalLimit() { return globalLimit; }

    public Lease acquire(String url, BooleanSupplier stopped) throws InterruptedException {
        URI uri = URI.create(url);
        int port = uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
        String host = uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
        Semaphore local;
        synchronized (this) { local = hosts.computeIfAbsent(host, ignored -> new AdjustableSemaphore(perHost)); }
        while (!stopped.getAsBoolean()) {
            if (!local.tryAcquire(100, TimeUnit.MILLISECONDS)) continue;
            boolean acquired = false;
            try {
                while (!stopped.getAsBoolean()) {
                    if (global.tryAcquire(100, TimeUnit.MILLISECONDS)) {
                        acquired = true;
                        return new Lease(local, global);
                    }
                }
            } finally {
                if (!acquired) local.release();
            }
        }
        throw new InterruptedException("Transfer stopped");
    }

    public static final class Lease implements AutoCloseable {
        private final Semaphore local;
        private final Semaphore global;
        private boolean closed;
        private Lease(Semaphore local, Semaphore global) { this.local = local; this.global = global; }
        @Override public synchronized void close() {
            if (!closed) { closed = true; global.release(); local.release(); }
        }
    }
}
