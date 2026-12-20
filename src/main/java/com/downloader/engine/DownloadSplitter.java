package com.downloader.engine;

import com.downloader.model.DownloadSegment;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a download file into non-overlapping, contiguous byte-range segments.
 */
public final class DownloadSplitter {

    private DownloadSplitter() {
    }

    /** Creates smaller work items for large files so idle workers can take more ranges. */
    public static List<DownloadSegment> splitForTransfer(long size, int threads, boolean ranges) {
        if (!ranges || size < 16L * 1024 * 1024 || threads <= 1) return split(size, threads, ranges);
        int chunks = (int) Math.min((long) threads * 4, size / (1024 * 1024));
        return split(size, chunks, true);
    }

    /**
     * Creates byte-range segments covering [0, totalSize - 1] completely without gaps or overlaps.
     *
     * @param totalSize        total file size in bytes, or <= 0 if unknown/empty
     * @param requestedThreads requested number of parallel connections
     * @param rangeSupported   whether the server supports HTTP byte-range requests
     * @return ordered list of DownloadSegment instances
     */
    public static List<DownloadSegment> split(long totalSize, int requestedThreads, boolean rangeSupported) {
        List<DownloadSegment> segments = new ArrayList<>();

        if (totalSize < 0) {
            // Unknown total length: single stream until EOF
            segments.add(new DownloadSegment(0, 0L, -1L));
            return segments;
        }

        if (totalSize == 0) {
            // Empty 0-byte file: single completed-at-0 marker segment
            segments.add(new DownloadSegment(0, 0L, -1L));
            return segments;
        }

        int effectiveThreads = Math.max(1, requestedThreads);
        if (!rangeSupported || effectiveThreads == 1) {
            segments.add(new DownloadSegment(0, 0L, totalSize - 1L));
            return segments;
        }

        int segmentCount = (int) Math.min(effectiveThreads, totalSize);
        long baseSegmentSize = totalSize / segmentCount;
        long remainder = totalSize % segmentCount;

        long currentStart = 0L;
        for (int i = 0; i < segmentCount; i++) {
            long segmentLength = baseSegmentSize + (i < remainder ? 1L : 0L);
            long currentEnd = currentStart + segmentLength - 1L;
            segments.add(new DownloadSegment(i, currentStart, currentEnd));
            currentStart = currentEnd + 1L;
        }

        return segments;
    }
}
