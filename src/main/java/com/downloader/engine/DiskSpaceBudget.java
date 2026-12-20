package com.downloader.engine;

import java.io.IOException;
import java.nio.file.*;
import java.util.HashMap;
import java.util.Map;

/** Tracks outstanding disk requirements across concurrent HTTP downloads. */
public final class DiskSpaceBudget {
    private final Map<String, Long> reserved = new HashMap<>();
    private volatile long minimumFreeBytes;
    public void setMinimumFreeMiB(int mib) { minimumFreeBytes = Math.max(0L, (long) mib * 1024 * 1024); }

    public synchronized Reservation reserve(Path directory, long needed) throws IOException {
        if (directory == null) return new Reservation(null, 0);
        needed = Math.max(0, needed);
        FileStore fileStore = Files.getFileStore(directory);
        String store = fileStore.toString();
        long outstanding = reserved.getOrDefault(store, 0L);
        long usable = fileStore.getUsableSpace();
        long available = Math.max(0, usable - Math.min(usable, outstanding));
        if (available < minimumFreeBytes || needed > available - minimumFreeBytes)
            throw new IOException("Insufficient disk space. Need " + needed + " bytes, with "
                    + outstanding + " bytes reserved for other downloads and " + minimumFreeBytes + " bytes kept free.");
        reserved.put(store, outstanding + needed);
        return new Reservation(store, needed);
    }
    public final class Reservation implements AutoCloseable {
        private final String store;
        private long remaining;
        private boolean closed;
        private Reservation(String store, long remaining) { this.store = store; this.remaining = remaining; }
        public void written(long bytes) {
            synchronized (DiskSpaceBudget.this) {
                if (closed || store == null) return;
                long delta = Math.min(remaining, Math.max(0, bytes));
                remaining -= delta; subtract(store, delta);
            }
        }
        @Override public void close() {
            synchronized (DiskSpaceBudget.this) {
                if (closed) return;
                closed = true;
                if (store != null) subtract(store, remaining);
                remaining = 0;
            }
        }
    }
    private void subtract(String store, long bytes) {
        long next = reserved.getOrDefault(store, 0L) - bytes;
        if (next <= 0) reserved.remove(store); else reserved.put(store, next);
    }
}
