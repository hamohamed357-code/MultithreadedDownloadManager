package com.downloader.intake;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class BrowserNativeHostTest {
    @TempDir Path dir;
    @Test void queuesOnlySupportedLinksAndReturnsFramedReply() throws Exception {
        String previous = System.getProperty("downloader.data.dir");
        System.setProperty("downloader.data.dir", dir.toString());
        try {
            byte[] json = new ObjectMapper().writeValueAsBytes(new BrowserInbox.Link("https://example.org/file"));
            ByteArrayOutputStream request = new ByteArrayOutputStream();
            request.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(json.length).array()); request.write(json);
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            BrowserNativeHost.exchange(new ByteArrayInputStream(request.toByteArray()), response);
            ByteBuffer framed = ByteBuffer.wrap(response.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
            int length = framed.getInt(); byte[] reply = new byte[length]; framed.get(reply);
            assertTrue(new ObjectMapper().readTree(reply).path("ok").asBoolean());
            try (var files = Files.list(BrowserInbox.directory())) { assertEquals(1, files.count()); }
            assertFalse(BrowserInbox.accepts("file:///example"));
        } finally {
            if (previous == null) System.clearProperty("downloader.data.dir"); else System.setProperty("downloader.data.dir", previous);
        }
    }
}
