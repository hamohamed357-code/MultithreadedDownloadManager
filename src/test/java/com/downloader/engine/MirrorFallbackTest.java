package com.downloader.engine;

import com.downloader.manager.DownloadManager;
import com.downloader.model.DownloadStatus;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MirrorFallbackTest {
    @TempDir Path dir;
    @Test void retriesFromMirrorWithExpectedDigest() throws Exception {
        byte[] bytes = new byte[128 * 1024]; new Random(9).nextBytes(bytes);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/good.bin", bytes, "\"v1\"", null, 0, 65536, null); server.start();
            var manager = new DownloadManager(new HttpDownloadClient(), new DownloadStateManager(dir.resolve("state.json")),
                    new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
            try {
                assertThrows(IllegalArgumentException.class, () -> manager.addDownload(server.url("/missing"), "file.bin",
                        dir.toString(), 4, null, null, List.of(server.url("/good.bin"))));
                var d = manager.addDownload(server.url("/missing"), "file.bin", dir.toString(), 4, null, hash,
                        List.of(server.url("/good.bin")));
                long end = System.nanoTime() + 20_000_000_000L;
                while (d.getStatus() != DownloadStatus.COMPLETED && System.nanoTime() < end) Thread.sleep(50);
                assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(d.getTargetFilePath())));
                assertEquals(1, d.getNextMirror());
            } finally { manager.shutdown(); }
        }
    }
}
