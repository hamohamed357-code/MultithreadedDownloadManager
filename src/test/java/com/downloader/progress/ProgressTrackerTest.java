package com.downloader.progress;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadStatus;
import com.downloader.util.SizeFormatter;
import com.downloader.util.TimeFormatter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProgressTrackerTest {

    @Test
    void calculatesPercentageAndRemainingTimeAccurately() {
        assertEquals(25.0, ProgressTracker.calculatePercentage(250, 1000), 0.001);
        assertEquals(100.0, ProgressTracker.calculatePercentage(1200, 1000), 0.001);
        assertEquals(0.0, ProgressTracker.calculatePercentage(500, -1), 0.001);

        assertEquals(10L, ProgressTracker.calculateEtaSeconds(1000L, 100.0));
        assertEquals(4L, ProgressTracker.calculateEtaSeconds(350L, 100.0));
        assertEquals(-1L, ProgressTracker.calculateEtaSeconds(1000L, 0.0));
    }

    @Test
    void aggregatesSegmentBytesAndTracksSpeed() throws InterruptedException {
        ProgressTracker tracker = new ProgressTracker();
        Download download = new Download("http://example.com/file.bin", "file.bin", System.getProperty("java.io.tmpdir"), 2);
        download.setTotalSize(10_000L);
        download.setStatus(DownloadStatus.DOWNLOADING);

        DownloadSegment s0 = new DownloadSegment(0, 0, 4999);
        DownloadSegment s1 = new DownloadSegment(1, 5000, 9999);
        download.setSegments(List.of(s0, s1));

        tracker.registerDownload(download);

        s0.addDownloadedBytes(2500L);
        tracker.onBytesDownloaded(download, 2500L);

        Thread.sleep(300);

        s1.addDownloadedBytes(2500L);
        tracker.onBytesDownloaded(download, 2500L);

        assertEquals(5000L, download.getDownloadedSize());
        assertEquals(50.0, download.getProgressPercentage(), 0.01);
        assertTrue(download.getCurrentSpeedBytesPerSec() > 0.0);
        assertTrue(download.getEstimatedRemainingSeconds() >= 0L);

        tracker.resetSpeed(download);
        assertEquals(0.0, download.getCurrentSpeedBytesPerSec());
        assertEquals(-1L, download.getEstimatedRemainingSeconds());
    }

    @Test
    void formatsSizeSpeedAndDurationStrings() {
        assertEquals("512 B", SizeFormatter.formatBytes(512));
        assertEquals("2.00 KB", SizeFormatter.formatBytes(2048));
        assertEquals("--", SizeFormatter.formatSpeed(0.0));
        assertTrue(SizeFormatter.formatSpeed(2048.0).contains("KB/s"));

        assertEquals("--", TimeFormatter.formatRemainingTime(-1));
        assertEquals("45s", TimeFormatter.formatRemainingTime(45));
        assertEquals("2m 05s", TimeFormatter.formatRemainingTime(125));
        assertEquals("1h 01m", TimeFormatter.formatRemainingTime(3665));
    }
}
