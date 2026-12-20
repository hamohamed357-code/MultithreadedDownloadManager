package com.downloader.engine.torrent;

import org.junit.jupiter.api.Test;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class TorrentSeedPolicyTest {
    @Test void stopsAtEitherLimit() {
        var policy = new TorrentSeedPolicy(5, 1.5);
        assertTrue(policy.enabled());
        assertFalse(policy.reached(TimeUnit.MINUTES.toNanos(4), 149, 100));
        assertTrue(policy.reached(0, 150, 100));
        assertTrue(policy.reached(TimeUnit.MINUTES.toNanos(5), 0, 100));
        assertFalse(new TorrentSeedPolicy(0, 0).enabled());
        assertFalse(new TorrentSeedPolicy(0, 1).reached(0, 100, 0));
    }
}
