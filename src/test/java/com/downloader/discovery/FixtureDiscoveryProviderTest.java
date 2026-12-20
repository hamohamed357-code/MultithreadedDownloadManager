package com.downloader.discovery;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class FixtureDiscoveryProviderTest {
    @Test void normalizesEpisodeSourcesAndMetadata() throws Exception {
        DiscoveryProvider provider = new FixtureDiscoveryProvider(Path.of("src/test/resources/discovery-fixture.json"));
        var title = provider.searchCatalog("series", "sample").get(0);
        var streams = provider.streams("series", title.id() + ":1:2");
        assertEquals(2, streams.size());
        assertEquals(DiscoveryProvider.SourceKind.HTTP, streams.get(0).kind());
        assertEquals("1080P", streams.get(0).quality());
        assertEquals("en", streams.get(0).language());
        assertEquals(12345L, streams.get(0).sizeBytes());
        assertEquals(DiscoveryProvider.SourceKind.TORRENT, streams.get(1).kind());
        assertEquals(4, streams.get(1).seeders());
        assertEquals("Local fixture", streams.get(1).provider());
    }
}
