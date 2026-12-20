package com.downloader.manager;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.TestHttpServer;
import com.downloader.model.*;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RecoveryIntegrationTest {
    @TempDir Path dir;

    private DownloadManager manager() {
        return new DownloadManager(new HttpDownloadClient(),
                new SqliteDownloadStateManager(dir.resolve("state.sqlite"), dir.resolve("legacy.json")),
                new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
    }
    private static void await(Download d, DownloadStatus status) throws Exception {
        await(d, status, 20);
    }
    private static void await(Download d, DownloadStatus status, int seconds) throws Exception {
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        while (d.getStatus() != status && System.nanoTime() < end) Thread.sleep(50);
        assertEquals(status, d.getStatus(), d.getErrorMessage());
    }
    @Test void truncatedPartialRestartsAndVerifies() throws Exception {
        byte[] bytes = new byte[256 * 1024]; new Random(42).nextBytes(bytes);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        try (var server = new TestHttpServer()) {
            server.addRangeEndpoint("/file", bytes, "\"v1\"", null, 0, 65536, null); server.start();
            Download d = new Download(server.url("/file"), "file.bin", dir.toString(), 2);
            d.setStatus(DownloadStatus.PAUSED); d.setTotalSize(bytes.length); d.setRangeSupported(true);
            d.seteTag("\"v1\""); d.setExpectedSha256(hash);
            DownloadSegment segment = new DownloadSegment(0, 0, bytes.length - 1);
            segment.setDownloadedBytes(100000); segment.setStatus(SegmentStatus.PAUSED);
            d.setSegments(List.of(segment)); d.recalculateDownloadedSize();
            Files.write(Path.of(d.getTempFilePath()), Arrays.copyOf(bytes, 1000));
            try (var store = new SqliteDownloadStateManager(dir.resolve("state.sqlite"), dir.resolve("legacy.json"))) {
                store.loadDownloads(); store.saveDownloads(List.of(d));
            }
            var manager = manager();
            try {
                manager.initialize(); Download restored = manager.getDownload(d.getId());
                manager.resumeDownload(d.getId()); await(restored, DownloadStatus.COMPLETED);
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(restored.getTargetFilePath())));
            } finally { manager.shutdown(); }
        }
    }

    @Test void scheduledQueueSurvivesRestart() throws Exception {
        byte[] bytes = new byte[65536];
        try (var server = new TestHttpServer()) {
            server.addRangeEndpoint("/file", bytes, "\"v1\"", null, 0, 65536, null); server.start();
            var first = manager();
            String id;
            try {
                first.initialize();
                var result = first.addCollectedDownloads(List.of(new com.downloader.organization.CollectedDownload(
                        server.url("/file"), "scheduled.bin", dir.toString(), 2, "Other", "", "", false,
                        2, System.currentTimeMillis() + 3600000)));
                assertEquals(1, result.added()); id = first.getDownloadsSnapshot().get(0).getId();
            } finally { first.shutdown(); }
            var second = manager();
            try {
                second.initialize(); Download restored = second.getDownload(id);
                assertEquals(DownloadStatus.QUEUED, restored.getStatus());
                second.updateScheduling(id, 2, 0); await(restored, DownloadStatus.COMPLETED);
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(restored.getTargetFilePath())));
            } finally { second.shutdown(); }
        }
    }

    @Test void repeatedShutdownAndResumePreserveVerifiedDownload() throws Exception {
        int cycles = Math.max(1, Math.min(100, Integer.getInteger("download.recovery.cycles", 3)));
        byte[] bytes = new byte[Math.max(2 * 1024 * 1024, cycles * 256 * 1024)]; new Random(123).nextBytes(bytes);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        try (var server = new TestHttpServer()) {
            server.addRangeEndpoint("/slow", bytes, "\"v1\"", null, 12, 4096, null); server.start();
            String id = null;
            long checkpoint = 0;
            for (int cycle = 0; cycle < cycles; cycle++) {
                var current = manager();
                try {
                    current.initialize();
                    Download d;
                    if (cycle == 0) {
                        d = current.addDownload(server.url("/slow"), "recovery.bin", dir.toString(), 4, null, hash);
                        id = d.getId();
                    } else {
                        d = current.getDownload(id);
                        assertEquals(DownloadStatus.PAUSED, d.getStatus());
                        assertTrue(d.getDownloadedSize() >= checkpoint);
                        current.resumeDownload(id);
                    }
                    long target = d.getDownloadedSize() + 32768;
                    long until = System.nanoTime() + 15_000_000_000L;
                    while (d.getDownloadedSize() < target && System.nanoTime() < until) Thread.sleep(20);
                    assertTrue(d.getDownloadedSize() >= target);
                    checkpoint = d.getDownloadedSize();
                } finally { current.shutdown(); }
            }
            var last = manager();
            try {
                last.initialize(); Download restored = last.getDownload(id);
                last.resumeDownload(id); await(restored, DownloadStatus.COMPLETED, cycles > 3 ? 120 : 20);
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(restored.getTargetFilePath())));
                assertEquals(hash, restored.getSha256Checksum());
            } finally { last.shutdown(); }
        }
    }
}
