package com.downloader.organization;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LinkCollectorTest {
    @Test void parsesTextCsvAndSequences() {
        var links = LinkCollector.parse("See https://EXAMPLE.com/a_(b),https://example.com/b.zip.\n"
                + "magnet:?xt=urn:btih:0123456789012345678901234567890123456789", false);
        assertEquals(3, links.size());
        assertEquals("https://EXAMPLE.com/a_(b)", links.get(0).url());
        assertEquals("b.zip", links.get(1).name());
        var csv = LinkCollector.parse("url,name,category\r\nhttps://example.com/a,\"A, B.pdf\",Work\r\n", true);
        assertEquals("A, B.pdf", csv.get(0).name());
        assertEquals("Work", csv.get(0).category());
        assertEquals("https://example.com/007.zip\nhttps://example.com/008.zip\n",
                LinkCollector.sequence("https://example.com/{n}.zip", 7, 8, 3));
        assertThrows(IllegalArgumentException.class, () -> LinkCollector.sequence("{n}", 0, 5000, 2));
        assertThrows(IllegalArgumentException.class, () -> LinkCollector.parse("url,name\n\"unfinished", true));
    }

    @Test void identitiesPreserveMeaningfulParts() {
        assertEquals(LinkCollector.identity("HTTPS://EXAMPLE.com:443/a?q=1#one"),
                LinkCollector.identity("https://example.com/a?q=1#two"));
        assertNotEquals(LinkCollector.identity("https://example.com/a?q=1"),
                LinkCollector.identity("https://example.com/a?q=2"));
        assertEquals(LinkCollector.identity("magnet:?xt=urn:btih:0123456789012345678901234567890123456789&dn=A"),
                LinkCollector.identity("magnet:?dn=B&xt=urn:btih:0123456789012345678901234567890123456789"));
    }

    @Test void categoriesRulesDestinationsAndNaming() {
        var rules = List.of(new CategoryRule("Work", ".pdf, docx", "example.com", "C:/Work"),
                new CategoryRule("Media", "", "media.example.com", ""));
        assertEquals("Work", DownloadOrganization.category("https://docs.example.com/a.pdf", "a.pdf", rules));
        assertEquals("Documents", DownloadOrganization.category("https://notexample.com/a.pdf", "a.pdf", rules));
        assertEquals("Media", DownloadOrganization.category("https://media.example.com/a.mp4", "a.mp4", rules));
        assertEquals("C:/Work", DownloadOrganization.destination("https://example.com/a.pdf", "a.pdf", rules, "fallback"));
        assertEquals("Video", DownloadOrganization.category("https://example.org/a.mkv", "a.mkv", List.of()));
        assertEquals("001-a-example.com.pdf",
                DownloadOrganization.name("a.pdf", "https://example.com/a.pdf", 1, "{index}-{name}-{host}.{ext}"));
    }
}
