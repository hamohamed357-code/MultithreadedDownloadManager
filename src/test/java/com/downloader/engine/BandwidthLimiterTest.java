package com.downloader.engine;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class BandwidthLimiterTest {
    @Test void limitsSmallRatesAndCanBeChangedOrStopped() throws Exception {
        var limiter = new BandwidthLimiter(8);
        assertTrue(limiter.await(8192, () -> false));
        long start = System.nanoTime();
        assertTrue(limiter.await(1024, () -> false));
        assertTrue(System.nanoTime() - start >= 80_000_000L);
        var stopped = new AtomicBoolean(true);
        assertFalse(limiter.await(1024, stopped::get));
        limiter.setKiBPerSecond(0);
        assertTrue(limiter.await(1_000_000, () -> false));
    }
}
