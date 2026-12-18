package com.downloader.engine;

import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class DownloadEngineTest {

    @TempDir
    Path tempDir;

    @Test
    void downloadsFileInParallelUsingByteRangesAndVerifiesChecksum() throws Exception {
        byte[] payload = createTestBytes(512 * 1024 + 137);
        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/parallel.bin", payload, "\"v1\"",
                    "attachment; filename=\"custom-name.bin\"", 0, 0, null);
            server.start();

            DownloadManager manager = createTestManager();
            try {
                String url = server.url("/parallel.bin");
                HttpDownloadClient.ProbeResult probe = manager.probeUrl(url);
                assertTrue(probe.isAccessible());
                assertTrue(probe.isRangeSupported());
                assertEquals("custom-name.bin", probe.getFileName());
                assertEquals(payload.length, probe.getContentLength());

                server.clearRecordedRangeHeaders();
                Download download = manager.addDownload(url, probe.getFileName(), tempDir.toString(), 4, probe);
                waitForTerminalStatus(download, 15_000);

                assertEquals(DownloadStatus.COMPLETED, download.getStatus(), download.getErrorMessage());
                assertTrue(download.isRangeSupported());
                assertEquals(4, download.getSegments().size());
                assertTrue(server.getRecordedRangeHeaders().size() >= 4);

                Path output = Path.of(download.getTargetFilePath());
                assertTrue(Files.exists(output));
                assertArrayEquals(payload, Files.readAllBytes(output));
                assertEquals(sha256Hex(payload), download.getSha256Checksum());
            } finally {
                manager.shutdown();
            }
        }
    }

    @Test
    void fallsBackToSingleStreamWhenServerDoesNotSupportRanges() throws Exception {
        byte[] payload = createTestBytes(256 * 1024 + 55);
        try (TestHttpServer server = new TestHttpServer()) {
            // Even if server lies with Accept-Ranges: bytes on HEAD, 200 on bytes=0-0 triggers fallback
            server.addNoRangeEndpoint("/norange.dat", payload, true);
            server.start();

            DownloadManager manager = createTestManager();
            try {
                Download download = manager.addDownload(server.url("/norange.dat"), "norange.dat", tempDir.toString(), 4);
                waitForTerminalStatus(download, 15_000);

                assertEquals(DownloadStatus.COMPLETED, download.getStatus(), download.getErrorMessage());
                assertFalse(download.isRangeSupported());
                assertEquals(1, download.getSegments().size());
                assertArrayEquals(payload, Files.readAllBytes(Path.of(download.getTargetFilePath())));
            } finally {
                manager.shutdown();
            }
        }
    }

    @Test
    void fallsBackToSingleStreamWhenServerReturnsInvalidContentRangeDuringParallelDownload() throws Exception {
        byte[] payload = createTestBytes(128 * 1024 + 19);
        try (TestHttpServer server = new TestHttpServer()) {
            server.addInvalidRangeResponseEndpoint("/bad206.bin", payload);
            server.start();

            DownloadManager manager = createTestManager();
            try {
                Download download = manager.addDownload(server.url("/bad206.bin"), "bad206.bin", tempDir.toString(), 4);
                waitForTerminalStatus(download, 15_000);

                assertEquals(DownloadStatus.COMPLETED, download.getStatus(), download.getErrorMessage());
                assertFalse(download.isRangeSupported());
                assertArrayEquals(payload, Files.readAllBytes(Path.of(download.getTargetFilePath())));
            } finally {
                manager.shutdown();
            }
        }
    }

    @Test
    void sparseTempFileHandlesHighOffsetWithoutBlocking() throws Exception {
        Path sparseFile = tempDir.resolve("sparse-18gb-test.part");
        long startNs = System.nanoTime();
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(
                sparseFile,
                java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.READ,
                java.nio.file.StandardOpenOption.WRITE,
                java.nio.file.StandardOpenOption.SPARSE)) {
            byte[] data = "END".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            long eighteenGbOffset = 18L * 1024L * 1024L * 1024L;
            ch.write(java.nio.ByteBuffer.wrap(data), eighteenGbOffset);
        }
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        assertTrue(elapsedMs < 2000L, "Sparse 18GB offset write should be near-instantaneous, took " + elapsedMs + "ms");
        assertTrue(Files.size(sparseFile) > 18L * 1024L * 1024L * 1024L);
    }

    private DownloadManager createTestManager() {
        Path appDir = tempDir.resolve("appdata-" + System.nanoTime());
        DownloadStateManager stateManager = new DownloadStateManager(appDir.resolve("downloads.json"));
        SettingsManager settingsManager = new SettingsManager(appDir.resolve("settings.json"));
        DownloadManager manager = new DownloadManager(
                new HttpDownloadClient(),
                stateManager,
                settingsManager,
                new ProgressTracker(),
                new FileVerifier()
        );
        manager.setRetryBaseDelayMs(20L);
        return manager;
    }

    private static void waitForTerminalStatus(Download download, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            DownloadStatus s = download.getStatus();
            if (s == DownloadStatus.COMPLETED || s == DownloadStatus.FAILED || s == DownloadStatus.CANCELLED) {
                return;
            }
            Thread.sleep(40);
        }
        fail("Timed out waiting for download completion. Current status: " + download.getStatus());
    }

    private static byte[] createTestBytes(int size) {
        byte[] bytes = new byte[size];
        new Random(42L).nextBytes(bytes);
        return bytes;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
