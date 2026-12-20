package com.downloader.engine;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AdaptiveConcurrencyTest {
    @Test void backsOffWhenAdditionalWorkersDoNotImproveRate() {
        var policy = new AdaptiveConcurrency(32, 0, 0);
        assertEquals(4, policy.target());
        assertEquals(8, policy.sample(2000, 2_000_000_000L));
        assertEquals(4, policy.sample(4000, 4_000_000_000L));
        assertEquals(4, policy.sample(10000, 6_000_000_000L));
    }
    @Test void largeFilesUseSmallerNonOverlappingWorkItems() {
        long size = 32L * 1024 * 1024 + 17;
        var segments = DownloadSplitter.splitForTransfer(size, 4, true);
        assertEquals(16, segments.size());
        long offset = 0;
        for (var segment : segments) { assertEquals(offset, segment.getStartByte()); offset = segment.getEndByte() + 1; }
        assertEquals(size, offset);
    }
}
