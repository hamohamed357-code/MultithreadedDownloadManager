package com.downloader.manager;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.TestHttpServer;
import com.downloader.model.DownloadStatus;
import com.downloader.organization.CollectedDownload;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BatchScheduleIntegrationTest {
    @TempDir Path dir;
    @Test void schedulesBatchThenReleasesSelectedDownloads() throws Exception {
        byte[] bytes = new byte[65536];
        try (var server = new TestHttpServer()) {
            server.addRangeEndpoint("/a", bytes, "\"a\"", null, 0, 65536, null);
            server.addRangeEndpoint("/b", bytes, "\"b\"", null, 0, 65536, null);
            server.start();
            var manager = new DownloadManager(new HttpDownloadClient(), new DownloadStateManager(dir.resolve("state.json")),
                    new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
            try {
                manager.initialize();
                long later = System.currentTimeMillis() + 3600000;
                var result = manager.addCollectedDownloads(List.of(
                        new CollectedDownload(server.url("/a"), "a.bin", dir.toString(), 2, "Other", "", "", false, 2, later),
                        new CollectedDownload(server.url("/b"), "b.bin", dir.toString(), 2, "Other", "", "", false, 0, later)));
                assertEquals(2, result.added());
                var downloads = manager.getDownloadsSnapshot();
                assertTrue(downloads.stream().allMatch(d -> d.getStatus() == DownloadStatus.QUEUED));
                assertEquals(2, downloads.get(0).getPriority());
                manager.updateScheduling(downloads.stream().map(d -> d.getId()).toList(), 1, 0L);
                long deadline = System.nanoTime() + 15_000_000_000L;
                while (downloads.stream().anyMatch(d -> d.getStatus() != DownloadStatus.COMPLETED)
                        && System.nanoTime() < deadline) Thread.sleep(50);
                for (var d : downloads) {
                    assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
                    assertEquals(1, d.getPriority());
                    assertArrayEquals(bytes, Files.readAllBytes(Path.of(d.getTargetFilePath())));
                }
            } finally { manager.shutdown(); }
        }
    }
}
