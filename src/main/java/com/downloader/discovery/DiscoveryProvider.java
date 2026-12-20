package com.downloader.discovery;

import java.io.IOException;
import java.util.List;

public interface DiscoveryProvider {
    enum SourceKind { HTTP, TORRENT }
    record Result(String title, String source, Integer fileIndex, SourceKind kind, String provider,
                  String quality, String language, Long sizeBytes, Integer seeders) {
        public Result(String title, String source, Integer fileIndex) {
            this(title, source, fileIndex, source != null && source.startsWith("magnet:") ? SourceKind.TORRENT : SourceKind.HTTP,
                    "", "", "", null, null);
        }
    }
    record CatalogItem(String id, String name, String year) {
        @Override public String toString() { return name + (year == null || year.isBlank() ? "" : " (" + year + ")"); }
    }
    default String name() { return getClass().getSimpleName(); }
    default List<CatalogItem> searchCatalog(String type, String query) throws IOException, InterruptedException { return List.of(); }
    List<Result> streams(String type, String videoId) throws IOException, InterruptedException;
}
