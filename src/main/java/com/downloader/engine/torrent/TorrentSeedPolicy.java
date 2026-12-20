package com.downloader.engine.torrent;

import java.util.concurrent.TimeUnit;

/** Stops seeding when either configured limit is reached. Zero disables that limit. */
record TorrentSeedPolicy(int minutes, double ratio) {
    boolean enabled() { return minutes > 0 || ratio > 0; }
    boolean reached(long elapsedNanos, long uploadedBytes, long wantedBytes) {
        return (minutes > 0 && elapsedNanos >= TimeUnit.MINUTES.toNanos(minutes))
                || (ratio > 0 && wantedBytes > 0 && (double) uploadedBytes / wantedBytes >= ratio);
    }
}
