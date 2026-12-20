package com.downloader.discovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class StremioProviderTest {
    @Test void normalizesSupportedStreamsAndDeduplicates() throws Exception {
        var json = new ObjectMapper().readTree("""
            {"streams":[
              {"title":"Direct", "url":"https://example.org/file.bin"},
              {"title":"Duplicate", "url":"https://example.org/file.bin"},
              {"title":"Torrent", "infoHash":"0123456789012345678901234567890123456789", "fileIdx":2},
              {"ytId":"unsupported"},
              {"url":"https://example.org/other", "behaviorHints":{"proxyHeaders":{}}}
            ]}
            """);
        var results = StremioProvider.parseStreams(json);
        assertEquals(2, results.size());
        assertEquals(2, results.get(1).fileIndex());
        assertTrue(results.get(1).source().startsWith("magnet:?xt=urn:btih:"));
    }

    @Test void requiresManifestUrl() {
        assertThrows(IllegalArgumentException.class, () -> new StremioProvider("https://example.org"));
    }

    @Test void refreshBypassesCacheAndRejectsAmbiguousResults() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new AtomicInteger();
        server.createContext("/stream/movie/id.json", exchange -> {
            int n = requests.incrementAndGet();
            String body = n == 1 ? "{\"streams\":[{\"title\":\"Movie\",\"url\":\"https://example.org/new\"}]}"
                    : "{\"streams\":[{\"title\":\"Movie\",\"url\":\"https://example.org/a\"},{\"title\":\"Movie\",\"url\":\"https://example.org/b\"}]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start();
        try {
            var link = new DiscoveryLink("http://127.0.0.1:" + server.getAddress().getPort() + "/manifest.json",
                    "movie", "id", "Movie", "", "", null);
            assertEquals("https://example.org/new", link.refresh("https://example.org/old"));
            assertNull(link.refresh("https://example.org/old"));
            assertEquals(2, requests.get());
        } finally { server.stop(0); }
    }

    @Test void searchesCatalogAndCachesStreams() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var streamRequests = new AtomicInteger();
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getRawPath();
            String body;
            if (path.equals("/manifest.json")) {
                body = """
                    {"catalogs":[{"type":"movie","id":"test","extra":[{"name":"search"}]}]}
                    """;
            } else if (path.equals("/catalog/movie/test/search=Sample%20Title.json")) {
                body = """
                    {"metas":[{"id":"tt123","name":"Sample Title","releaseInfo":"2024"}]}
                    """;
            } else if (path.equals("/stream/movie/tt123.json")) {
                streamRequests.incrementAndGet();
                body = """
                    {"streams":[{"title":"Direct","url":"https://example.org/file.bin"}]}
                    """;
            } else {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        try {
            var provider = new StremioProvider("http://127.0.0.1:" + server.getAddress().getPort() + "/manifest.json");
            var titles = provider.searchCatalog("movie", "Sample Title");
            assertEquals(1, titles.size());
            assertEquals("tt123", titles.get(0).id());
            assertEquals(1, provider.streams("movie", titles.get(0).id()).size());
            assertEquals(1, provider.streams("movie", titles.get(0).id()).size());
            assertEquals(1, streamRequests.get());
        } finally { server.stop(0); }
    }
}
