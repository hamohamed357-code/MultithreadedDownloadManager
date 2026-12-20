package com.downloader.engine;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.SegmentStatus;
import java.util.ArrayList;
import java.util.Comparator;

/** Reassigns the unwritten tail of a slow range to an idle worker. */
final class SegmentRedistributor {
    private static final long MIN_TAIL = 1024L * 1024;
    private SegmentRedistributor() { }

    static DownloadSegment splitLargest(Download download, int maxSegments) {
        synchronized (download) {
            var segments = download.getSegments();
            if (!download.isRangeSupported() || segments.size() >= maxSegments) return null;
            DownloadSegment largest = null;
            int nextIndex = 0;
            for (var segment : segments) {
                nextIndex = Math.max(nextIndex, segment.getIndex() + 1);
                if (segment.getStatus() == SegmentStatus.DOWNLOADING
                        && segment.getRemainingBytes() >= MIN_TAIL * 2
                        && (largest == null || segment.getRemainingBytes() > largest.getRemainingBytes())) largest = segment;
            }
            if (largest == null) return null;
            synchronized (largest) {
                long remaining = largest.getRemainingBytes();
                if (largest.getStatus() != SegmentStatus.DOWNLOADING || remaining < MIN_TAIL * 2) return null;
                long split = largest.getCurrentStartByte() + remaining / 2;
                var tail = new DownloadSegment(nextIndex, split, largest.getEndByte());
                largest.setEndByte(split - 1);
                var updated = new ArrayList<>(segments);
                updated.add(tail);
                updated.sort(Comparator.comparingLong(DownloadSegment::getStartByte));
                download.setSegments(updated);
                return tail;
            }
        }
    }
}
