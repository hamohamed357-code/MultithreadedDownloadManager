package com.downloader.discovery;

/** Identifies a selected provider result without depending on its temporary URL. */
public record DiscoveryLink(String manifest, String type, String videoId, String title,
                            String quality, String language, Long sizeBytes) {
    public static DiscoveryLink of(String manifest, String type, String videoId, DiscoveryProvider.Result result) {
        return new DiscoveryLink(manifest, type, videoId, result.title(), result.quality(), result.language(), result.sizeBytes());
    }

    /** Ambiguous or changed results require the user to select a stream again. */
    public String refresh(String oldUrl) throws java.io.IOException, InterruptedException {
        var matches = new StremioProvider(manifest).freshStreams(type, videoId).stream()
                .filter(r -> r.kind() == DiscoveryProvider.SourceKind.HTTP
                        && java.util.Objects.equals(title, r.title())
                        && java.util.Objects.equals(quality, r.quality())
                        && java.util.Objects.equals(language, r.language())
                        && java.util.Objects.equals(sizeBytes, r.sizeBytes()))
                .map(DiscoveryProvider.Result::source).distinct().toList();
        if (matches.size() != 1 || matches.get(0).equals(oldUrl)) return null;
        return matches.get(0);
    }
}
