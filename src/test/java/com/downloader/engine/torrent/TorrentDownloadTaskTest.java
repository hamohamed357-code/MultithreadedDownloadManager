package com.downloader.engine.torrent;

import com.downloader.engine.ManagedDownloadTask;
import com.downloader.engine.TaskListener;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TorrentDownloadTaskTest {
    @TempDir Path directory;

    @Test void validatesMagnetLinks() {
        assertTrue(TorrentSources.isMagnet("magnet:?xt=urn:btih:0123456789012345678901234567890123456789"));
        assertTrue(TorrentSources.isMagnet("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Ubuntu 24.04 [LTS]&tr=udp://tracker.example.org:6969"));
        assertTrue(TorrentSources.isMagnet("magnet:?dn=Sample+Movie&xt.1=urn%3Abtih%3AA1B2C3D4E5F60718293A4B5C6D7E8F9012345678"));
        assertTrue(TorrentSources.isMagnet("magnet:?xt=urn:btih:MFRGGZDFMZTWQ2LKNNWG23TPOBYXE43U"));
        assertEquals("Ubuntu 24.04 [LTS]", TorrentSources.displayName(
                "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Ubuntu%2024.04%20%5BLTS%5D"));
        assertEquals("Sample Movie", TorrentSources.displayName(
                "magnet:?dn=Sample+Movie&xt=urn:btih:0123456789012345678901234567890123456789"));
        assertFalse(TorrentSources.isMagnet("https://example.org"));
        assertFalse(TorrentSources.isMagnet("magnet:?xt=urn:btih:invalid"));
    }

    @Test void verifiesExistingLocalTorrentAndSavesCheckpoint() throws Exception {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows")
                && System.getProperty("os.arch").equalsIgnoreCase("amd64"));
        byte[] content = "local torrent fixture".getBytes(StandardCharsets.UTF_8);
        Files.write(directory.resolve("fixture.bin"), content);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("d4:infod6:lengthi" + content.length + "e4:name11:fixture.bin12:piece lengthi16384e6:pieces20:").getBytes(StandardCharsets.US_ASCII));
        out.write(MessageDigest.getInstance("SHA-1").digest(content));
        out.write("ee".getBytes(StandardCharsets.US_ASCII));
        byte[] metadata = out.toByteArray();
        assertEquals("fixture.bin", TorrentSources.describe(metadata).files().get(0).path());
        Download d = new Download();
        d.setSourceType("TORRENT");
        d.setDestinationDirectory(directory.toString());
        d.setTorrentMetadata(Base64.getEncoder().encodeToString(metadata));
        CountDownLatch finished = new CountDownLatch(1);
        TaskListener listener = new TaskListener() {
            public void onDownloadUpdated(Download d) { }
            public void onPersistenceRequested(Download d) { }
            public void onPeriodicPersistenceRequested(Download d) { }
            public void onTaskFinished(ManagedDownloadTask task) { finished.countDown(); }
        };
        TorrentDownloadTask task = new TorrentDownloadTask(d, listener);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(task);
            assertTrue(finished.await(30, TimeUnit.SECONDS), "Torrent task timed out");
            assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
            assertEquals(content.length, d.getDownloadedSize());
            assertNotNull(d.getTorrentResumeData());
        } finally { task.requestCancel(); executor.shutdownNow(); }
    }
}
