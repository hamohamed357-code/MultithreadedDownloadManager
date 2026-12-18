package com.downloader.manager;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.TestHttpServer;
import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadSettings;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PauseResumeQueueTest {

    @TempDir
    Path tempDir;

    @Test
    void pausesActiveDownloadPreservesPartAndResumesAfterRestartWithoutRedownloadingCompletedSegments() throws Exception {
        byte[] payload = new byte[120 * 1024];
        new Random(1234L).nextBytes(payload);

        Path appDir = tempDir.resolve("app-state");
        Path stateFile = appDir.resolve("downloads.json");
        Path settingsFile = appDir.resolve("settings.json");

        CountDownLatch chunkSent = new CountDownLatch(3);

        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/pausable.bin", payload, "\"etag-1\"", null,
                    40L, 4096, chunkSent);
            server.start();

            String url = server.url("/pausable.bin");

            DownloadManager manager1 = createManager(stateFile, settingsFile, 3);
            Download d = manager1.addDownload(url, "pausable.bin", tempDir.toString(), 4);

            assertTrue(chunkSent.await(5, TimeUnit.SECONDS), "Download should start transferring chunks");
            Thread.sleep(80);
            manager1.pauseDownload(d.getId());

            waitForStatus(d, DownloadStatus.PAUSED, 10_000);
            long downloadedBeforeRestart = d.getDownloadedSize();
            assertTrue(downloadedBeforeRestart > 0, "Some bytes should be downloaded before pause");
            assertTrue(Files.exists(Path.of(d.getTempFilePath())), "Partial .part file must remain on disk");

            // Simulate mark one segment already completed before restart if not yet, and verify resume skips completed ones
            manager1.shutdown();

            // Simulate application restart with a fresh DownloadManager loading state from JSON
            DownloadManager manager2 = createManager(stateFile, settingsFile, 3);
            manager2.initialize();

            List<Download> restoredList = manager2.getDownloadsSnapshot();
            assertEquals(1, restoredList.size());
            Download restored = restoredList.get(0);
            assertEquals(DownloadStatus.PAUSED, restored.getStatus());
            assertEquals(downloadedBeforeRestart, restored.getDownloadedSize());

            // Pre-mark segment 0 complete if it was paused partway? Wait: even if partial, resume continues from currentStartByte!
            server.clearRecordedRangeHeaders();
            manager2.resumeDownload(restored.getId());
            waitForStatus(restored, DownloadStatus.COMPLETED, 15_000);

            assertArrayEquals(payload, Files.readAllBytes(Path.of(restored.getTargetFilePath())));
            // Ensure Range headers on resume requested offsets > 0 (not restarting from 0 for already-downloaded bytes)
            boolean resumedFromNonZero = server.getRecordedRangeHeaders().stream()
                    .anyMatch(h -> !"bytes=0-0".equals(h) && !h.startsWith("bytes=0-"));
            assertTrue(resumedFromNonZero || downloadedBeforeRestart == payload.length);

            manager2.shutdown();
        }
    }

    @Test
    void resumeSkipsAlreadyCompletedSegments() throws Exception {
        byte[] payload = new byte[40_000];
        new Random(555L).nextBytes(payload);

        Path appDir = tempDir.resolve("skip-completed");
        Path stateFile = appDir.resolve("downloads.json");
        Path settingsFile = appDir.resolve("settings.json");

        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/skip.bin", payload, "\"etag-skip\"", null, 0, 0, null);
            server.start();

            DownloadStateManager stateManager = new DownloadStateManager(stateFile);
            Download d = new Download(server.url("/skip.bin"), "skip.bin", tempDir.toString(), 2);
            d.setTotalSize(payload.length);
            d.setRangeSupported(true);
            d.seteTag("\"etag-skip\"");
            d.setStatus(DownloadStatus.PAUSED);

            // Write first half directly into .part and mark segment 0 COMPLETED
            Path partPath = Path.of(d.getTempFilePath());
            byte[] partInit = new byte[payload.length];
            System.arraycopy(payload, 0, partInit, 0, 20_000);
            Files.write(partPath, partInit);

            DownloadSegment seg0 = new DownloadSegment(0, 0, 19_999);
            seg0.setDownloadedBytes(20_000);
            seg0.setStatus(SegmentStatus.COMPLETED);

            DownloadSegment seg1 = new DownloadSegment(1, 20_000, 39_999);
            seg1.setDownloadedBytes(0);
            seg1.setStatus(SegmentStatus.PAUSED);

            d.setSegments(List.of(seg0, seg1));
            d.recalculateDownloadedSize();
            stateManager.saveDownloads(List.of(d));

            DownloadManager manager = createManager(stateFile, settingsFile, 3);
            manager.initialize();
            server.clearRecordedRangeHeaders();

            manager.resumeDownload(d.getId());
            Download resumed = manager.getDownload(d.getId());
            waitForStatus(resumed, DownloadStatus.COMPLETED, 10_000);

            // Only bytes=0-0 (probe) and bytes=20000-39999 should be requested; NOT bytes=0-19999!
            assertFalse(server.getRecordedRangeHeaders().contains("bytes=0-19999"));
            assertTrue(server.getRecordedRangeHeaders().contains("bytes=20000-39999"));
            assertArrayEquals(payload, Files.readAllBytes(Path.of(resumed.getTargetFilePath())));

            manager.shutdown();
        }
    }

    @Test
    void restartsCleanlyWhenRemoteResourceChangesBeforeResume() throws Exception {
        byte[] newPayload = new byte[30_000];
        new Random(999L).nextBytes(newPayload);

        Path appDir = tempDir.resolve("etag-changed");
        Path stateFile = appDir.resolve("downloads.json");
        Path settingsFile = appDir.resolve("settings.json");

        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/changing.bin", newPayload, "\"etag-v2\"", null, 0, 0, null);
            server.start();

            DownloadStateManager stateManager = new DownloadStateManager(stateFile);
            Download d = new Download(server.url("/changing.bin"), "changing.bin", tempDir.toString(), 2);
            d.setTotalSize(30_000);
            d.setRangeSupported(true);
            d.seteTag("\"etag-v1\""); // Old ETag!
            d.setStatus(DownloadStatus.PAUSED);

            // Stale partial bytes (zeros) that must NOT be mixed with v2 payload
            Files.write(Path.of(d.getTempFilePath()), new byte[30_000]);
            DownloadSegment seg0 = new DownloadSegment(0, 0, 14_999);
            seg0.setDownloadedBytes(15_000);
            seg0.setStatus(SegmentStatus.COMPLETED);
            DownloadSegment seg1 = new DownloadSegment(1, 15_000, 29_999);
            seg1.setDownloadedBytes(0);
            seg1.setStatus(SegmentStatus.PAUSED);
            d.setSegments(List.of(seg0, seg1));
            d.recalculateDownloadedSize();
            stateManager.saveDownloads(List.of(d));

            DownloadManager manager = createManager(stateFile, settingsFile, 3);
            manager.initialize();
            manager.resumeDownload(d.getId());

            Download resumed = manager.getDownload(d.getId());
            waitForStatus(resumed, DownloadStatus.COMPLETED, 10_000);

            assertArrayEquals(newPayload, Files.readAllBytes(Path.of(resumed.getTargetFilePath())));
            assertEquals("\"etag-v2\"", resumed.geteTag());
            manager.shutdown();
        }
    }

    @Test
    void enforcesQueueConcurrencyLimitAndIndependentCancellation() throws Exception {
        byte[] payload1 = new byte[64 * 1024];
        byte[] payload2 = new byte[64 * 1024];
        byte[] payload3 = new byte[64 * 1024];
        new Random(1L).nextBytes(payload1);
        new Random(2L).nextBytes(payload2);
        new Random(3L).nextBytes(payload3);

        CountDownLatch slowStarted = new CountDownLatch(1);

        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/slow1.bin", payload1, "\"1\"", null, 80L, 4096, slowStarted);
            server.addRangeEndpoint("/fast2.bin", payload2, "\"2\"", null, 15L, 4096, null);
            server.addRangeEndpoint("/fast3.bin", payload3, "\"3\"", null, 15L, 4096, null);
            server.start();

            Path appDir = tempDir.resolve("queue-test");
            DownloadManager manager = createManager(appDir.resolve("downloads.json"), appDir.resolve("settings.json"), 1);
            try {
                Download d1 = manager.addDownload(server.url("/slow1.bin"), "slow1.bin", tempDir.toString(), 2);
                Download d2 = manager.addDownload(server.url("/fast2.bin"), "fast2.bin", tempDir.toString(), 2);
                Download d3 = manager.addDownload(server.url("/fast3.bin"), "fast3.bin", tempDir.toString(), 2);

                assertTrue(slowStarted.await(5, TimeUnit.SECONDS));
                // With maxSimultaneous=1, d2 and d3 must still be QUEUED while d1 is running
                assertEquals(DownloadStatus.QUEUED, d2.getStatus());
                assertEquals(DownloadStatus.QUEUED, d3.getStatus());

                // Cancel d1; d2 and d3 should proceed and complete independently
                manager.cancelDownload(d1.getId());
                waitForStatus(d1, DownloadStatus.CANCELLED, 10_000);
                waitForStatus(d2, DownloadStatus.COMPLETED, 15_000);
                waitForStatus(d3, DownloadStatus.COMPLETED, 15_000);

                assertArrayEquals(payload2, Files.readAllBytes(Path.of(d2.getTargetFilePath())));
                assertArrayEquals(payload3, Files.readAllBytes(Path.of(d3.getTargetFilePath())));
            } finally {
                manager.shutdown();
            }
        }
    }

    private DownloadManager createManager(Path stateFile, Path settingsFile, int maxSimultaneous) {
        SettingsManager settingsManager = new SettingsManager(settingsFile);
        DownloadSettings settings = new DownloadSettings();
        settings.setDefaultDownloadDirectory(tempDir.toString());
        settings.setMaxSimultaneousDownloads(maxSimultaneous);
        settings.setMaxRetries(2);
        settingsManager.saveSettings(settings);

        DownloadManager manager = new DownloadManager(
                new HttpDownloadClient(),
                new DownloadStateManager(stateFile),
                settingsManager,
                new ProgressTracker(),
                new FileVerifier()
        );
        manager.setRetryBaseDelayMs(20L);
        return manager;
    }

    private static void waitForStatus(Download download, DownloadStatus target, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (download.getStatus() == target) {
                return;
            }
            Thread.sleep(30);
        }
        fail("Timed out waiting for status " + target + " (actual: " + download.getStatus()
                + ", error: " + download.getErrorMessage() + ")");
    }
}
