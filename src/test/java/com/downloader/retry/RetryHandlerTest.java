package com.downloader.retry;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.TestHttpServer;
import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadSettings;
import com.downloader.model.DownloadStatus;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RetryHandlerTest {

    @TempDir
    Path tempDir;

    @Test
    void computesExponentialBackoffAndFiltersPermanentErrors() {
        RetryHandler handler = new RetryHandler(3, 100L);

        assertEquals(100L, handler.computeBackoffDelayMs(1));
        assertEquals(200L, handler.computeBackoffDelayMs(2));
        assertEquals(400L, handler.computeBackoffDelayMs(3));

        assertTrue(handler.canRetry(0, new SocketTimeoutException("timeout")));
        assertTrue(handler.canRetry(2, new RetryHandler.HttpStatusException(503, "Service Unavailable")));
        assertFalse(handler.canRetry(3, new IOException("limit reached")));
        assertFalse(handler.canRetry(0, new RetryHandler.HttpStatusException(404, "Not Found")));
        assertFalse(handler.canRetry(0, new RetryHandler.NonRetryableDownloadException("permanent")));
    }

    @Test
    void retriesTransientFailuresAndCompletesDownload() throws Exception {
        byte[] payload = new byte[128 * 1024];
        new Random(99L).nextBytes(payload);
        AtomicInteger failures = new AtomicInteger(0);

        try (TestHttpServer server = new TestHttpServer()) {
            // Fail first 2 segment requests with 503, succeed on 3rd attempt
            server.addFlakyRangeEndpoint("/flaky.bin", payload, 2, failures);
            server.start();

            DownloadManager manager = createManager(3);
            try {
                Download download = manager.addDownload(server.url("/flaky.bin"), "flaky.bin", tempDir.toString(), 2);
                waitForStatus(download, 15_000);

                assertEquals(DownloadStatus.COMPLETED, download.getStatus(), download.getErrorMessage());
                assertArrayEquals(payload, Files.readAllBytes(Path.of(download.getTargetFilePath())));
                assertTrue(failures.get() >= 3);
            } finally {
                manager.shutdown();
            }
        }
    }

    @Test
    void stopsAfterConfiguredRetryLimitAndMarksFailed() throws Exception {
        byte[] payload = new byte[64 * 1024];
        new Random(7L).nextBytes(payload);
        AtomicInteger failures = new AtomicInteger(0);

        try (TestHttpServer server = new TestHttpServer()) {
            // Fail 10 times so maxRetries=2 is exhausted
            server.addFlakyRangeEndpoint("/always-fail.bin", payload, 10, failures);
            server.start();

            DownloadManager manager = createManager(2);
            try {
                Download download = manager.addDownload(server.url("/always-fail.bin"), "always-fail.bin", tempDir.toString(), 2);
                waitForStatus(download, 15_000);

                assertEquals(DownloadStatus.FAILED, download.getStatus());
                assertNotNull(download.getErrorMessage());
            } finally {
                manager.shutdown();
            }
        }
    }

    private DownloadManager createManager(int maxRetries) {
        Path appDir = tempDir.resolve("app-" + System.nanoTime());
        SettingsManager settingsManager = new SettingsManager(appDir.resolve("settings.json"));
        DownloadSettings settings = new DownloadSettings();
        settings.setDefaultDownloadDirectory(tempDir.toString());
        settings.setMaxRetries(maxRetries);
        settingsManager.saveSettings(settings);

        DownloadManager manager = new DownloadManager(
                new HttpDownloadClient(),
                new DownloadStateManager(appDir.resolve("downloads.json")),
                settingsManager,
                new ProgressTracker(),
                new FileVerifier()
        );
        manager.setRetryBaseDelayMs(25L);
        return manager;
    }

    private static void waitForStatus(Download download, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            DownloadStatus s = download.getStatus();
            if (s == DownloadStatus.COMPLETED || s == DownloadStatus.FAILED || s == DownloadStatus.CANCELLED) {
                return;
            }
            Thread.sleep(40);
        }
        fail("Timed out waiting for download finish. Status: " + download.getStatus());
    }
}
