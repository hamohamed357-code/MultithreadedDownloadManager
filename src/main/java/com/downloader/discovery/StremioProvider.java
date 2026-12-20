package com.downloader.discovery;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.torrent.TorrentSources;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Reads streams from a user-configured Stremio-compatible addon. */
public final class StremioProvider implements DiscoveryProvider {
    private final String base;
    private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private record Cached(long time, List<Result> results) { }
    private static final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private static final Pattern QUALITY = Pattern.compile("(?i)\\b(2160p|1080p|720p|480p|360p|4k)\\b");
    @Override public String name() { return URI.create(base).getHost(); }
    private final ObjectMapper mapper = new ObjectMapper();

    public StremioProvider(String manifestUrl) {
        HttpDownloadClient.validateAndParseUrl(manifestUrl);
        URI uri = URI.create(manifestUrl);
        if (uri.getRawQuery() != null || uri.getRawFragment() != null || !manifestUrl.endsWith("/manifest.json"))
            throw new IllegalArgumentException("Enter the addon URL ending in /manifest.json.");
        base = manifestUrl.substring(0, manifestUrl.length() - "/manifest.json".length());
    }

    @Override public List<Result> streams(String type, String videoId) throws IOException, InterruptedException {
        if (!(type.equals("movie") || type.equals("series")) || videoId == null || videoId.isBlank())
            throw new IllegalArgumentException("Choose movie or series and enter a video ID.");
        String id = encode(videoId.trim());
        String endpoint = base + "/stream/" + type + "/" + id + ".json";
        Cached cached = cache.get(endpoint);
        if (cached != null && System.currentTimeMillis() - cached.time < 120000) return cached.results;
        List<Result> results = freshStreams(type, videoId);
        if (cache.size() >= 128) cache.clear();
        cache.put(endpoint, new Cached(System.currentTimeMillis(), results));
        return results;
    }

    /** Bypass the short-lived search cache when replacing an expired link. */
    public List<Result> freshStreams(String type, String videoId) throws IOException, InterruptedException {
        if (!("movie".equals(type) || "series".equals(type)) || videoId == null || videoId.isBlank())
            throw new IllegalArgumentException("Choose movie or series and enter a video ID.");
        return List.copyOf(parseStreams(fetch(base + "/stream/" + type + "/" + encode(videoId.trim()) + ".json"), name()));
    }

    @Override public List<CatalogItem> searchCatalog(String type, String query) throws IOException, InterruptedException {
        if (!("movie".equals(type) || "series".equals(type)) || query == null || query.isBlank())
            throw new IllegalArgumentException("Enter a title to search.");
        JsonNode manifest = fetch(base + "/manifest.json");
        Map<String, CatalogItem> found = new LinkedHashMap<>();
        for (JsonNode catalog : manifest.path("catalogs")) {
            if (!type.equals(catalog.path("type").asText())) continue;
            boolean searchable = false;
            for (JsonNode extra : catalog.path("extra")) if ("search".equals(extra.path("name").asText())) searchable = true;
            for (JsonNode extra : catalog.path("extraSupported")) if ("search".equals(extra.asText())) searchable = true;
            String id = catalog.path("id").asText("");
            if (!searchable || id.isBlank()) continue;
            JsonNode response = fetch(base + "/catalog/" + type + "/" + encode(id) + "/search=" + encode(query.trim()) + ".json");
            for (JsonNode item : response.path("metas")) {
                String itemId = item.path("id").asText("");
                if (!itemId.isBlank()) found.putIfAbsent(itemId, new CatalogItem(itemId,
                        item.path("name").asText(itemId), item.path("releaseInfo").asText("")));
            }
        }
        return new ArrayList<>(found.values());
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }

    private JsonNode fetch(String endpoint) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(20)).GET().build();
        var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = pending.get();
            if (response.statusCode() != 200) throw new IOException("Addon returned HTTP " + response.statusCode());
            byte[] data = response.body();
            if (data.length > 2 * 1024 * 1024) throw new IOException("Addon response is too large.");
            return mapper.readTree(data);
        } catch (InterruptedException ex) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw ex;
        } catch (java.util.concurrent.ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IOException io) throw io;
            throw new IOException("Addon request failed.", cause);
        }
    }

    static List<Result> parseStreams(JsonNode root) {
        return parseStreams(root, "");
    }

    static List<Result> parseStreams(JsonNode root, String provider) {
        var unique = new LinkedHashMap<String, Result>();
        if (root == null || !root.path("streams").isArray()) return List.of();
        for (JsonNode node : root.path("streams")) {
            String source = node.path("url").asText("");
            Integer fileIndex = null;
            if (source.isBlank()) {
                String hash = node.path("infoHash").asText("");
                if (!hash.matches("(?i)[0-9a-f]{40}")) continue;
                source = "magnet:?xt=urn:btih:" + hash;
                if (node.path("fileIdx").isInt() && node.path("fileIdx").asInt() >= 0) fileIndex = node.path("fileIdx").asInt();
            } else {
                try { HttpDownloadClient.validateAndParseUrl(source); }
                catch (IllegalArgumentException ex) { continue; }
                // The HTTP engine does not support addon-provided request headers.
                if (node.path("behaviorHints").has("proxyHeaders")) continue;
            }
            String title = node.path("title").asText(node.path("name").asText("Stream"));
            var matcher = QUALITY.matcher(node.path("name").asText("") + " " + title);
            String quality = matcher.find() ? matcher.group(1).toUpperCase(java.util.Locale.ROOT) : "";
            String language = node.path("language").asText("");
            JsonNode size = node.path("behaviorHints").path("videoSize");
            Long bytes = size.isIntegralNumber() && size.canConvertToLong() && size.asLong() >= 0 ? size.asLong() : null;
            JsonNode seeders = node.path("seeders");
            Integer peers = seeders.isIntegralNumber() && seeders.canConvertToInt() && seeders.asInt() >= 0 ? seeders.asInt() : null;
            var kind = source.startsWith("magnet:") ? SourceKind.TORRENT : SourceKind.HTTP;
            unique.putIfAbsent(source + "#" + fileIndex, new Result(title, source, fileIndex, kind, provider, quality, language, bytes, peers));
        }
        return new ArrayList<>(unique.values());
    }
}
