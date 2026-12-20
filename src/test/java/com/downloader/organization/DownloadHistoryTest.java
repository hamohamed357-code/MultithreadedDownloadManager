package com.downloader.organization;

import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import org.junit.jupiter.api.Test;
import java.io.StringWriter;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DownloadHistoryTest {
    private Download entry(String name, DownloadStatus status, long date, long size) {
        Download d = new Download();
        d.setFileName(name); d.setStatus(status); d.setCreatedAtEpochMs(date); d.setTotalSize(size);
        return d;
    }
    @Test void selectsAndSortsRetainedHistory() {
        var completed = entry("z.zip", DownloadStatus.COMPLETED, 100, 20);
        var failed = entry("a.zip", DownloadStatus.FAILED, 200, 10);
        var seeding = entry("b.zip", DownloadStatus.SEEDING, 150, 30);
        assertTrue(DownloadHistory.contains(completed));
        assertTrue(DownloadHistory.contains(failed));
        assertTrue(DownloadHistory.contains(seeding));
        assertTrue(DownloadHistory.contains(entry("x", DownloadStatus.CANCELLED, 0, 0)));
        assertFalse(DownloadHistory.contains(entry("x", DownloadStatus.DOWNLOADING, 0, 0)));
        var entries = new ArrayList<>(List.of(completed, failed, seeding));
        entries.sort(DownloadHistory.comparator(DownloadHistory.Order.NEWEST));
        assertEquals(List.of(failed, seeding, completed), entries);
        entries.sort(DownloadHistory.comparator(DownloadHistory.Order.NAME));
        assertEquals(List.of(failed, seeding, completed), entries);
        entries.sort(DownloadHistory.comparator(DownloadHistory.Order.SIZE));
        assertEquals(List.of(seeding, completed, failed), entries);
        entries.sort(DownloadHistory.comparator(DownloadHistory.Order.OLDEST));
        assertEquals(List.of(completed, seeding, failed), entries);
    }
    @Test void exportsQuotedRowsWithoutSourceUrls() throws Exception {
        var d = entry("a, \"quoted\"\nfile.zip", DownloadStatus.COMPLETED, 1000, 42);
        d.setUrl("https://example.org/private"); d.setDownloadedSize(42);
        var out = new StringWriter();
        DownloadHistory.writeCsv(out, List.of(DownloadHistory.Row.of(d)));
        assertTrue(out.toString().contains("\"a, \"\"quoted\"\"\nfile.zip\""));
        assertTrue(out.toString().contains("1970-01-01T00:00:01Z"));
        assertFalse(out.toString().contains("private"));
    }
}
