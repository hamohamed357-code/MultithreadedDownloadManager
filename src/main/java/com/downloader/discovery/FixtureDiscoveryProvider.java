package com.downloader.discovery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Local, deterministic provider for development and integration tests. */
public final class FixtureDiscoveryProvider implements DiscoveryProvider {
    private final JsonNode root;
    public FixtureDiscoveryProvider(Path file) throws IOException {
        if (Files.size(file) > 2 * 1024 * 1024) throw new IOException("Fixture is too large.");
        root = new ObjectMapper().readTree(file.toFile());
        if (root == null || !root.isObject()) throw new IOException("Invalid discovery fixture.");
    }
    @Override public String name() { return "Local fixture"; }
    @Override public List<CatalogItem> searchCatalog(String type, String query) {
        var results = new ArrayList<CatalogItem>();
        String needle = query == null ? "" : query.toLowerCase(Locale.ROOT);
        for (JsonNode item : root.path("catalog").path(type)) {
            String id = item.path("id").asText(""), name = item.path("name").asText("");
            if (!id.isBlank() && name.toLowerCase(Locale.ROOT).contains(needle))
                results.add(new CatalogItem(id, name, item.path("year").asText("")));
        }
        return List.copyOf(results);
    }
    @Override public List<Result> streams(String type, String videoId) {
        return List.copyOf(StremioProvider.parseStreams(root.path("streams").path(type).path(videoId), name()));
    }
}
