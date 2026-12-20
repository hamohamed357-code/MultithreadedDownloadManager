package com.downloader.intake;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.TestHttpServer;
import com.downloader.manager.DownloadManager;
import com.downloader.model.DownloadStatus;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class BrowserQueueIntegrationTest {
    @TempDir Path dir;
    @Test void browserHandoffCompletesThroughDesktopQueue() throws Exception {
        // Keep the application-wide log handler outside the temporary inbox.
        com.downloader.util.AppLogger.init();
        String previous = System.getProperty("downloader.data.dir");
        System.setProperty("downloader.data.dir", dir.resolve("app").toString());
        byte[] payload = new byte[8192];
        try (var server = new TestHttpServer()) {
            server.addRangeEndpoint("/file.bin", payload, "\"v1\"", null, 0, 8192, null);
            server.start();
            var settings = new SettingsManager(dir.resolve("settings.json"));
            var config = settings.loadSettings();
            config.setDefaultDownloadDirectory(dir.resolve("files").toString());
            settings.saveSettings(config);
            var manager = new DownloadManager(new HttpDownloadClient(), new DownloadStateManager(dir.resolve("state.json")),
                    settings, new ProgressTracker(), new FileVerifier());
            try {
                manager.initialize();
                byte[] json = new ObjectMapper().writeValueAsBytes(new BrowserInbox.Link(server.url("/file.bin")));
                var request = new ByteArrayOutputStream();
                request.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(json.length).array());
                request.write(json);
                var response = new ByteArrayOutputStream();
                BrowserNativeHost.exchange(new ByteArrayInputStream(request.toByteArray()), response);
                var framed = ByteBuffer.wrap(response.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
                byte[] reply = new byte[framed.getInt()]; framed.get(reply);
                assertTrue(new ObjectMapper().readTree(reply).path("ok").asBoolean());
                long deadline = System.nanoTime() + 20_000_000_000L;
                while ((manager.getDownloadsSnapshot().isEmpty()
                        || manager.getDownloadsSnapshot().get(0).getStatus() != DownloadStatus.COMPLETED)
                        && System.nanoTime() < deadline) Thread.sleep(50);
                assertEquals(1, manager.getDownloadsSnapshot().size());
                var download = manager.getDownloadsSnapshot().get(0);
                assertEquals(DownloadStatus.COMPLETED, download.getStatus(), download.getErrorMessage());
                assertArrayEquals(payload, Files.readAllBytes(Path.of(download.getTargetFilePath())));
            } finally { manager.shutdown(); }
        } finally {
            if (previous == null) System.clearProperty("downloader.data.dir"); else System.setProperty("downloader.data.dir", previous);
        }
    }
}
