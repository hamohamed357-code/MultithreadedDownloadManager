package com.downloader.manager;

import com.downloader.discovery.DiscoveryLink;
import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.TestHttpServer;
import com.downloader.model.*;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class DiscoveryRefreshIntegrationTest {
    @TempDir Path dir;

    private DownloadManager manager() {
        return new DownloadManager(new HttpDownloadClient(),
                new SqliteDownloadStateManager(dir.resolve("state.sqlite"), dir.resolve("legacy.json")),
                new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
    }

    private static void await(Download d, DownloadStatus expected) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        while (d.getStatus() != expected && System.nanoTime() < end) Thread.sleep(30);
        assertEquals(expected, d.getStatus(), d.getErrorMessage());
    }

    @Test void expiredDuringTransferRefreshesOnce() throws Exception {
        byte[] bytes = new byte[128 * 1024]; new Random(9).nextBytes(bytes);
        try (var files = new TestHttpServer()) {
            files.addRangeEndpoint("/new", bytes, "\"v1\"", null, 0, 65536, null); files.start();
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var requests = new AtomicInteger();
            server.createContext("/old", e -> {
                if (e.getRequestMethod().equals("HEAD")) {
                    e.getResponseHeaders().set("Content-Length", Integer.toString(bytes.length));
                    e.sendResponseHeaders(200, -1);
                } else if ("bytes=0-0".equals(e.getRequestHeaders().getFirst("Range"))) {
                    e.getResponseHeaders().set("Content-Range", "bytes 0-0/" + bytes.length);
                    e.sendResponseHeaders(206, 1); e.getResponseBody().write(bytes, 0, 1);
                } else { e.sendResponseHeaders(403, -1); }
                e.close();
            });
            server.createContext("/stream/movie/id.json", e -> {
                requests.incrementAndGet();
                byte[] body = ("{\"streams\":[{\"title\":\"Movie\",\"url\":\"" + files.url("/new") + "\"}]}").getBytes(StandardCharsets.UTF_8);
                e.sendResponseHeaders(200, body.length); e.getResponseBody().write(body); e.close();
            });
            server.start();
            var m = manager();
            try {
                m.initialize();
                var link = new DiscoveryLink(base + "/manifest.json", "movie", "id", "Movie", "", "", null);
                Download d = m.addDiscoveryDownload(base + "/old", "file.bin", dir.toString(), 2, link, true);
                await(d, DownloadStatus.COMPLETED);
                assertEquals(files.url("/new"), d.getUrl());
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(d.getTargetFilePath())));
                assertEquals(1, requests.get());
            } finally { m.shutdown(); server.stop(0); }
        }
    }

    @Test void partialRestartRequiresExplicitPermissionAcrossRestart() throws Exception {
        byte[] bytes = new byte[65536]; new Random(4).nextBytes(bytes);
        try (var files = new TestHttpServer()) {
            files.addRangeEndpoint("/new", bytes, "\"v1\"", null, 0, 65536, null); files.start();
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            server.createContext("/old", e -> { e.sendResponseHeaders(410, -1); e.close(); });
            server.createContext("/stream/movie/id.json", e -> {
                byte[] body = ("{\"streams\":[{\"title\":\"Movie\",\"url\":\"" + files.url("/new") + "\"}]}").getBytes(StandardCharsets.UTF_8);
                e.sendResponseHeaders(200, body.length); e.getResponseBody().write(body); e.close();
            });
            server.start();
            try {
                for (boolean allow : new boolean[]{false, true}) {
                    Download d = new Download(base + "/old", "file.bin", dir.toString(), 2);
                    d.setStatus(DownloadStatus.PAUSED); d.setTotalSize(bytes.length); d.setRangeSupported(true);
                    var segment = new DownloadSegment(0, 0, bytes.length - 1);
                    segment.setDownloadedBytes(1024); d.setSegments(List.of(segment)); d.recalculateDownloadedSize();
                    d.setDiscoveryLink(new DiscoveryLink(base + "/manifest.json", "movie", "id", "Movie", "", "", null));
                    d.setRestartExpiredDiscovery(allow);
                    Files.write(Path.of(d.getTempFilePath()), Arrays.copyOf(bytes, 1024));
                    try (var store = new SqliteDownloadStateManager(dir.resolve("state.sqlite"), dir.resolve("legacy.json"))) {
                        store.loadDownloads(); store.saveDownloads(List.of(d));
                    }
                    var m = manager();
                    try {
                        m.initialize(); Download restored = m.getDownload(d.getId());
                        m.resumeDownload(d.getId());
                        await(restored, allow ? DownloadStatus.COMPLETED : DownloadStatus.FAILED);
                        if (allow) assertArrayEquals(bytes, Files.readAllBytes(Path.of(restored.getTargetFilePath())));
                        else assertArrayEquals(Arrays.copyOf(bytes, 1024), Files.readAllBytes(Path.of(restored.getTempFilePath())));
                    } finally { m.shutdown(); }
                }
            } finally { server.stop(0); }
        }
    }
}
