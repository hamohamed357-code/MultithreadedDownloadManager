package com.downloader.engine;

import com.downloader.model.DownloadSegment;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DownloadSplitterTest {

    @Test
    void splitsEvenFileSizeAcrossThreads() {
        long totalSize = 100L * 1024L * 1024L; // 100 MB
        List<DownloadSegment> segments = DownloadSplitter.split(totalSize, 4, true);

        assertEquals(4, segments.size());
        long expectedLength = totalSize / 4;
        long cursor = 0;
        for (int i = 0; i < segments.size(); i++) {
            DownloadSegment seg = segments.get(i);
            assertEquals(i, seg.getIndex());
            assertEquals(cursor, seg.getStartByte());
            assertEquals(expectedLength, seg.getExpectedLength());
            cursor = seg.getEndByte() + 1;
        }
        assertEquals(totalSize, cursor);
    }

    @Test
    void splitsUnevenFileSizeWithoutGapsOrOverlaps() {
        long totalSize = 1003L;
        List<DownloadSegment> segments = DownloadSplitter.split(totalSize, 4, true);

        assertEquals(4, segments.size());
        long covered = 0;
        long expectedStart = 0;
        for (DownloadSegment seg : segments) {
            assertEquals(expectedStart, seg.getStartByte());
            assertTrue(seg.getEndByte() >= seg.getStartByte());
            covered += seg.getExpectedLength();
            expectedStart = seg.getEndByte() + 1;
        }
        assertEquals(totalSize, covered);
        assertEquals(totalSize - 1, segments.get(segments.size() - 1).getEndByte());
    }

    @Test
    void clampsSegmentCountWhenThreadsExceedByteSize() {
        long totalSize = 3L;
        List<DownloadSegment> segments = DownloadSplitter.split(totalSize, 16, true);

        assertEquals(3, segments.size());
        assertEquals(0L, segments.get(0).getStartByte());
        assertEquals(0L, segments.get(0).getEndByte());
        assertEquals(1L, segments.get(1).getStartByte());
        assertEquals(1L, segments.get(1).getEndByte());
        assertEquals(2L, segments.get(2).getStartByte());
        assertEquals(2L, segments.get(2).getEndByte());
    }

    @Test
    void fallsBackToSingleSegmentWhenRangesUnsupported() {
        long totalSize = 50_000L;
        List<DownloadSegment> segments = DownloadSplitter.split(totalSize, 8, false);

        assertEquals(1, segments.size());
        assertEquals(0L, segments.get(0).getStartByte());
        assertEquals(totalSize - 1, segments.get(0).getEndByte());
    }

    @Test
    void handlesUnknownAndZeroSizesSafely() {
        List<DownloadSegment> unknown = DownloadSplitter.split(-1L, 4, true);
        assertEquals(1, unknown.size());
        assertEquals(0L, unknown.get(0).getStartByte());
        assertEquals(-1L, unknown.get(0).getEndByte());

        List<DownloadSegment> empty = DownloadSplitter.split(0L, 4, true);
        assertEquals(1, empty.size());
        assertEquals(-1L, empty.get(0).getEndByte());
    }
}
