package com.downloader.engine;

import com.downloader.manager.DownloadManager;
import com.downloader.model.*;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PhaseThreeTest {
    @TempDir Path dir;

    @Test void splitsOnlyUnwrittenTail() {
        Download d = new Download();
        d.setRangeSupported(true);
        long mib = 1024L * 1024;
        DownloadSegment original = new DownloadSegment(0, 0, 8 * mib - 1);
        original.setDownloadedBytes(mib);
        original.setStatus(SegmentStatus.DOWNLOADING);
        d.setSegments(List.of(original));
        DownloadSegment tail = SegmentRedistributor.splitLargest(d, 4);
        assertNotNull(tail);
        assertEquals(original.getEndByte() + 1, tail.getStartByte());
        assertEquals(8 * mib - 1, tail.getEndByte());
        assertEquals(mib, original.getDownloadedBytes());
        assertEquals(SegmentStatus.PENDING, tail.getStatus());
        assertNull(SegmentRedistributor.splitLargest(d, 2));
    }

    @Test void readsMetalinkInPriorityOrder() throws Exception {
        String hash = "a".repeat(64);
        Path path = dir.resolve("sample.meta4");
        Files.writeString(path, "<metalink xmlns=\"urn:ietf:params:xml:ns:metalink\"><file name=\"sample.bin\">"
                + "<size>123</size><hash type=\"sha-256\">" + hash + "</hash>"
                + "<url priority=\"2\">https://example.org/b</url>"
                + "<url priority=\"1\">https://example.org/a</url></file></metalink>");
        var file = MetalinkReader.read(path).get(0);
        assertEquals("sample.bin", file.name());
        assertEquals(hash, file.sha256());
        assertEquals(List.of("https://example.org/a", "https://example.org/b"), file.urls());
        Files.writeString(path, "<!DOCTYPE metalink><metalink/>");
        assertThrows(IOException.class, () -> MetalinkReader.read(path));
    }

    @Test void diskReservationsReleaseAndRejectImpossibleRequests() throws Exception {
        DiskSpaceBudget budget = new DiskSpaceBudget();
        assertThrows(IOException.class, () -> budget.reserve(dir, Long.MAX_VALUE));
        try (var reservation = budget.reserve(dir, 1024)) {
            reservation.written(512);
            reservation.written(4096);
        }
        try (var reservation = budget.reserve(dir, 1024)) { assertNotNull(reservation); }
    }

    @Test void parallelMirrorsProduceVerifiedFile() throws Exception {
        byte[] bytes = new byte[4 * 1024 * 1024];
        new Random(42).nextBytes(bytes);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        try (TestHttpServer primary = new TestHttpServer(); TestHttpServer mirror = new TestHttpServer()) {
            primary.addRangeEndpoint("/file", bytes, "\"a\"", null, 1, 65536, null);
            mirror.addRangeEndpoint("/file", bytes, "\"b\"", null, 1, 65536, null);
            primary.start(); mirror.start();
            var manager = new DownloadManager(new HttpDownloadClient(), new DownloadStateManager(dir.resolve("state.json")),
                    new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
            try {
                var d = manager.addDownload(primary.url("/file"), "file.bin", dir.toString(), 4, null, hash,
                        List.of(mirror.url("/file")), true);
                long deadline = System.nanoTime() + 30_000_000_000L;
                while (d.getStatus() != DownloadStatus.COMPLETED && System.nanoTime() < deadline) Thread.sleep(50);
                assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(d.getTargetFilePath())));
                assertTrue(primary.getRecordedRangeHeaders().stream().anyMatch(s -> !s.equals("bytes=0-0")));
                assertTrue(mirror.getRecordedRangeHeaders().stream().anyMatch(s -> !s.equals("bytes=0-0")));
            } finally { manager.shutdown(); }
        }
    }

    @Test void mixedContentRestartsFromPrimary() throws Exception {
        byte[] good = new byte[2 * 1024 * 1024];
        byte[] bad = new byte[good.length];
        new Random(19).nextBytes(good);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(good));
        try (TestHttpServer primary = new TestHttpServer(); TestHttpServer mirror = new TestHttpServer()) {
            primary.addRangeEndpoint("/file", good, "\"a\"", null, 0, 65536, null);
            mirror.addRangeEndpoint("/file", bad, "\"b\"", null, 0, 65536, null);
            primary.start(); mirror.start();
            var manager = new DownloadManager(new HttpDownloadClient(), new DownloadStateManager(dir.resolve("state.json")),
                    new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
            try {
                var d = manager.addDownload(primary.url("/file"), "file.bin", dir.toString(), 4, null, hash,
                        List.of(mirror.url("/file")), true);
                long deadline = System.nanoTime() + 20_000_000_000L;
                while (d.getStatus() != DownloadStatus.COMPLETED && System.nanoTime() < deadline) Thread.sleep(50);
                assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
                assertFalse(d.isParallelMirrors());
                assertArrayEquals(good, Files.readAllBytes(Path.of(d.getTargetFilePath())));
            } finally { manager.shutdown(); }
        }
    }
}
