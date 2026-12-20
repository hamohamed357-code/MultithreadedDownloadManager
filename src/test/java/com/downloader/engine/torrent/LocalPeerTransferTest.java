package com.downloader.engine.torrent;

import com.downloader.engine.ManagedDownloadTask;
import com.downloader.engine.TaskListener;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import com.downloader.playback.TorrentPlaybackService;
import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.swig.libtorrent;
import com.frostwire.jlibtorrent.swig.error_code;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalPeerTransferTest {
    @TempDir Path dir;

    @Test void magnetWaitsForFileSelectionBeforeDownloading() throws Exception {
        assumeTrue(TorrentRuntime.isSupported());
        TorrentRuntime.prepare();
        Path seedDir = Files.createDirectory(dir.resolve("seed"));
        Path bundle = Files.createDirectory(seedDir.resolve("bundle"));
        Path dest = Files.createDirectory(dir.resolve("download"));
        byte[] first = new byte[16384], second = new byte[16384];
        new Random(11).nextBytes(first); new Random(12).nextBytes(second);
        Files.write(bundle.resolve("first.bin"), first); Files.write(bundle.resolve("second.bin"), second);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("d4:infod5:filesld6:lengthi16384e4:pathl9:first.bineed6:lengthi16384e4:pathl10:second.bineee"
                + "4:name6:bundle12:piece lengthi16384e6:pieces40:").getBytes(StandardCharsets.US_ASCII));
        var sha = MessageDigest.getInstance("SHA-1"); out.write(sha.digest(first)); out.write(sha.digest(second));
        out.write("ee".getBytes(StandardCharsets.US_ASCII));
        TorrentInfo info = new TorrentInfo(out.toByteArray());
        SessionManager seed = new SessionManager();
        TorrentSession client = new TorrentSession(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0")
                .enableDht(false).broadcastLSD(false)));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        TorrentDownloadTask task = null;
        try {
            seed.start(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0").enableDht(false).broadcastLSD(false)));
            AddTorrentParams params = AddTorrentParams.createInstance();
            params.torrentInfo(info); params.savePath(seedDir.toString());
            params.flags(params.flags().and_(libtorrent.getAuto_managed().inv()).and_(libtorrent.getPaused().inv()));
            error_code error = new error_code();
            TorrentHandle seedHandle = new TorrentHandle(seed.swig().add_torrent(params.swig(), error));
            assertEquals(0, error.value()); await(() -> seedHandle.status().isSeeding(), 20);
            Download d = new Download(); d.setSourceType("TORRENT"); d.setUrl(info.makeMagnetUri());
            d.setFileName("Magnet");
            d.setDestinationDirectory(dest.toString()); d.setTorrentSelectionPending(true);
            CountDownLatch done = new CountDownLatch(1);
            task = new TorrentDownloadTask(d, listener(done), 0, 0, new Semaphore(0), client);
            executor.submit(task);
            SessionManager session = client.get();
            await(() -> { var h = session.find(info.infoHash()); return h != null && h.isValid(); }, 10);
            session.find(info.infoHash()).swig().connect_peer(new TcpEndpoint("127.0.0.1", seed.swig().listen_port()).swig());
            await(() -> d.getStatus() == DownloadStatus.AWAITING_SELECTION && !d.getTorrentFiles().isEmpty(), 25);
            assertEquals("bundle", d.getFileName());
            assertNotNull(d.getTorrentMetadata());
            assertEquals(0, d.getDownloadedSize());
            d.setSelectedFiles(List.of(1)); d.setTorrentSelectionPending(false);
            assertTrue(done.await(30, TimeUnit.SECONDS));
            assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
            assertArrayEquals(second, Files.readAllBytes(dest.resolve("bundle/second.bin")));
            assertFalse(Files.exists(dest.resolve("bundle/first.bin")));
        } finally {
            if (task != null) task.requestCancel();
            executor.shutdownNow(); executor.awaitTermination(10, TimeUnit.SECONDS); client.close(); seed.stop();
        }
    }

    @Test void fetchMagnetReadsFilesAndSizesWithoutDownloadingPayload() throws Exception {
        assumeTrue(TorrentRuntime.isSupported());
        TorrentRuntime.prepare();
        Path seedDir = Files.createDirectory(dir.resolve("seed-fetch"));
        Path bundle = Files.createDirectory(seedDir.resolve("bundle"));
        byte[] first = new byte[16384], second = new byte[16384];
        new Random(21).nextBytes(first); new Random(22).nextBytes(second);
        Files.write(bundle.resolve("first.bin"), first); Files.write(bundle.resolve("second.bin"), second);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("d4:infod5:filesld6:lengthi16384e4:pathl9:first.bineed6:lengthi16384e4:pathl10:second.bineee"
                + "4:name6:bundle12:piece lengthi16384e6:pieces40:").getBytes(StandardCharsets.US_ASCII));
        var sha = MessageDigest.getInstance("SHA-1"); out.write(sha.digest(first)); out.write(sha.digest(second));
        out.write("ee".getBytes(StandardCharsets.US_ASCII));
        TorrentInfo info = new TorrentInfo(out.toByteArray());
        SessionManager seed = new SessionManager();
        TorrentSession client = new TorrentSession(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0")
                .enableDht(false).broadcastLSD(false)));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            seed.start(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0").enableDht(false).broadcastLSD(false)));
            AddTorrentParams params = AddTorrentParams.createInstance();
            params.torrentInfo(info); params.savePath(seedDir.toString());
            params.flags(params.flags().and_(libtorrent.getAuto_managed().inv()).and_(libtorrent.getPaused().inv()));
            error_code error = new error_code();
            TorrentHandle seedHandle = new TorrentHandle(seed.swig().add_torrent(params.swig(), error));
            assertEquals(0, error.value()); await(() -> seedHandle.status().isSeeding(), 20);

            SessionManager clientSm = client.get();
            Future<byte[]> lookup = executor.submit(() -> client.fetchMagnet(info.makeMagnetUri(), 20, () -> false));
            await(() -> { var h = clientSm.find(info.infoHash()); return h != null && h.isValid(); }, 10);
            clientSm.find(info.infoHash()).swig().connect_peer(new TcpEndpoint("127.0.0.1", seed.swig().listen_port()).swig());

            byte[] metadata = lookup.get(25, TimeUnit.SECONDS);
            TorrentSources.Description desc = TorrentSources.describe(metadata);
            assertEquals("bundle", desc.name());
            assertEquals(2, desc.files().size());
            assertEquals(32768L, desc.totalSize());
        } finally {
            executor.shutdownNow(); executor.awaitTermination(10, TimeUnit.SECONDS); client.close(); seed.stop();
        }
    }

    @Test void recheckVerifiesWithoutDownloadingOrChangingFiles() throws Exception {
        assumeTrue(TorrentRuntime.isSupported());
        TorrentRuntime.prepare();
        byte[] content = new byte[128 * 1024];
        new Random(77).nextBytes(content);
        byte[] metadata = metadata(content);
        Path destination = Files.createDirectory(dir.resolve("recheck"));
        Path file = destination.resolve("fixture.mp4");
        Files.write(file, content);
        TorrentSession session = new TorrentSession(new SessionParams(new SettingsPack()
                .listenInterfaces("127.0.0.1:0").enableDht(false).broadcastLSD(false)));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Download d = new Download();
            d.setSourceType("TORRENT"); d.setDestinationDirectory(destination.toString());
            d.setTorrentMetadata(Base64.getEncoder().encodeToString(metadata));
            for (boolean corrupt : new boolean[]{false, true}) {
                byte[] actual = content.clone();
                if (corrupt) { actual[100] ^= 1; Files.write(file, actual); }
                d.setTorrentRecheck(true);
                CountDownLatch done = new CountDownLatch(1);
                executor.submit(new TorrentDownloadTask(d, listener(done), 0, 0, new Semaphore(0), session));
                assertTrue(done.await(20, TimeUnit.SECONDS), "Recheck timed out");
                assertEquals(corrupt ? DownloadStatus.PAUSED : DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
                assertFalse(d.isTorrentRecheck());
                assertArrayEquals(actual, Files.readAllBytes(file));
                assertFalse(d.getTorrentFiles().isEmpty());
            }
        } finally { executor.shutdownNow(); executor.awaitTermination(10, TimeUnit.SECONDS); session.close(); }
    }

    @Test void downloadsOnlySelectedFilesFromLocalPeer() throws Exception {
        assumeTrue(TorrentRuntime.isSupported());
        TorrentRuntime.prepare();
        Path seedDir = Files.createDirectory(dir.resolve("seed"));
        Path bundle = Files.createDirectory(seedDir.resolve("bundle"));
        Path dest = Files.createDirectory(dir.resolve("download"));
        byte[] first = new byte[16384], second = new byte[16384];
        new Random(11).nextBytes(first); new Random(12).nextBytes(second);
        Files.write(bundle.resolve("first.bin"), first); Files.write(bundle.resolve("second.bin"), second);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("d4:infod5:filesld6:lengthi16384e4:pathl9:first.bineed6:lengthi16384e4:pathl10:second.bineee"
                + "4:name6:bundle12:piece lengthi16384e6:pieces40:").getBytes(StandardCharsets.US_ASCII));
        var sha = MessageDigest.getInstance("SHA-1"); out.write(sha.digest(first)); out.write(sha.digest(second));
        out.write("ee".getBytes(StandardCharsets.US_ASCII));
        byte[] metadata = out.toByteArray(); TorrentInfo info = new TorrentInfo(metadata);
        assertTrue(info.isValid());
        SessionManager seed = new SessionManager();
        TorrentSession client = new TorrentSession(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0")
                .enableDht(false).broadcastLSD(false)));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        TorrentDownloadTask task = null;
        try {
            seed.start(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0").enableDht(false).broadcastLSD(false)));
            AddTorrentParams p = AddTorrentParams.createInstance(); p.torrentInfo(info); p.savePath(seedDir.toString());
            p.flags(p.flags().and_(libtorrent.getAuto_managed().inv()).and_(libtorrent.getPaused().inv()));
            error_code error = new error_code();
            TorrentHandle seedHandle = new TorrentHandle(seed.swig().add_torrent(p.swig(), error));
            assertEquals(0, error.value()); await(() -> seedHandle.status().isSeeding(), 20);
            int port = seed.swig().listen_port(); assertTrue(port > 0);
            Download d = new Download(); d.setSourceType("TORRENT"); d.setDestinationDirectory(dest.toString());
            d.setTorrentMetadata(Base64.getEncoder().encodeToString(metadata)); d.setSelectedFiles(List.of(1));
            CountDownLatch done = new CountDownLatch(1);
            task = new TorrentDownloadTask(d, listener(done), 0, 0, new Semaphore(0), client);
            executor.submit(task); SessionManager session = client.get();
            await(() -> d.getStatus() == DownloadStatus.DOWNLOADING, 15);
            session.find(info.infoHash()).swig().connect_peer(new TcpEndpoint("127.0.0.1", port).swig());
            assertTrue(done.await(30, TimeUnit.SECONDS), "Selected-file transfer timed out");
            assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
            assertArrayEquals(second, Files.readAllBytes(dest.resolve("bundle/second.bin")));
            assertFalse(Files.exists(dest.resolve("bundle/first.bin")));
        } finally {
            if (task != null) task.requestCancel();
            executor.shutdownNow(); executor.awaitTermination(10, TimeUnit.SECONDS); client.close(); seed.stop();
        }
    }

    @Test void magnetPauseResumeAndVerifiedPlaybackBetweenLocalPeers() throws Exception {
        assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows")
                && System.getProperty("os.arch").equalsIgnoreCase("amd64"));
        TorrentRuntime.prepare();
        Path seedDir = Files.createDirectory(dir.resolve("seed"));
        Path dest = Files.createDirectory(dir.resolve("download"));
        byte[] content = new byte[512 * 1024]; new Random(42).nextBytes(content);
        Files.write(seedDir.resolve("fixture.mp4"), content);
        Files.write(dest.resolve("fixture.mp4"), Arrays.copyOf(content, 16384));
        byte[] metadata = metadata(content);
        TorrentInfo info = new TorrentInfo(metadata);
        SessionParams local = new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0")
                .enableDht(false).broadcastLSD(false));
        SessionManager seed = new SessionManager();
        TorrentSession client = new TorrentSession(new SessionParams(new SettingsPack().listenInterfaces("127.0.0.1:0")
                .enableDht(false).broadcastLSD(false)));
        TorrentPlaybackService playback = new TorrentPlaybackService();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        TorrentDownloadTask task = null;
        try {
            seed.start(local);
            AddTorrentParams seedParams = AddTorrentParams.createInstance();
            seedParams.torrentInfo(info); seedParams.savePath(seedDir.toString());
            seedParams.flags(seedParams.flags().and_(libtorrent.getAuto_managed().inv()).and_(libtorrent.getPaused().inv()));
            error_code seedError = new error_code();
            TorrentHandle seedHandle = new TorrentHandle(seed.swig().add_torrent(seedParams.swig(), seedError));
            assertEquals(0, seedError.value(), seedError.message());
            await(() -> seedHandle.status().isSeeding(), 20);
            int port = seed.swig().listen_port(); assertTrue(port > 0);
            Download d = new Download(); d.setSourceType("TORRENT"); d.setUrl(info.makeMagnetUri());
            d.setDestinationDirectory(dest.toString());
            CountDownLatch paused = new CountDownLatch(1);
            task = new TorrentDownloadTask(d, listener(paused), 0, 0, new Semaphore(0), client, playback);
            executor.submit(task);
            SessionManager session = client.get();
            await(() -> { var h = session.find(info.infoHash()); return h != null && h.isValid(); }, 10);
            TorrentHandle handle = session.find(info.infoHash());
            handle.setDownloadLimit(8192);
            handle.swig().connect_peer(new TcpEndpoint("127.0.0.1", port).swig());
            await(() -> !playback.files(d.getId()).isEmpty(), 25);
            URI player = playback.openPlayer(d.getId(), 0);
            var page = HttpClient.newHttpClient().send(HttpRequest.newBuilder(player).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("Buffering torrent pieces"));
            assertTrue(page.body().contains("Loading requested position"));
            URI url = playback.open(d.getId(), 0);
            var request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(35)).header("Range", "bytes=0-1023").build();
            var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(206, response.statusCode());
            assertArrayEquals(Arrays.copyOf(content, 1024), response.body());
            var seek = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(35))
                    .header("Range", "bytes=16384-17407").build();
            var clientHttp = HttpClient.newHttpClient();
            var a = clientHttp.sendAsync(seek, HttpResponse.BodyHandlers.ofByteArray());
            var b = clientHttp.sendAsync(seek, HttpResponse.BodyHandlers.ofByteArray());
            assertArrayEquals(Arrays.copyOfRange(content, 16384, 17408), a.get(35, TimeUnit.SECONDS).body());
            assertArrayEquals(Arrays.copyOfRange(content, 16384, 17408), b.get(35, TimeUnit.SECONDS).body());
            task.requestPause(); assertTrue(paused.await(20, TimeUnit.SECONDS));
            assertEquals(DownloadStatus.PAUSED, d.getStatus()); assertNotNull(d.getTorrentResumeData());

            CountDownLatch completed = new CountDownLatch(1);
            task = new TorrentDownloadTask(d, listener(completed), 0, 0, new Semaphore(0), client, playback);
            executor.submit(task);
            await(() -> d.getStatus() == DownloadStatus.DOWNLOADING || d.getStatus() == DownloadStatus.FAILED, 15);
            assertNotEquals(DownloadStatus.FAILED, d.getStatus(), d.getErrorMessage());
            TorrentHandle resumed = session.find(info.infoHash());
            resumed.setDownloadLimit(0);
            resumed.swig().connect_peer(new TcpEndpoint("127.0.0.1", port).swig());
            assertTrue(completed.await(40, TimeUnit.SECONDS), "Resumed transfer timed out");
            assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
            assertArrayEquals(content, Files.readAllBytes(dest.resolve("fixture.mp4")));
        } finally {
            if (task != null) task.requestCancel();
            executor.shutdownNow(); executor.awaitTermination(10, TimeUnit.SECONDS);
            playback.close(); client.close(); seed.stop();
        }
    }

    private static TaskListener listener(CountDownLatch done) {
        return new TaskListener() {
            public void onDownloadUpdated(Download d) { }
            public void onPersistenceRequested(Download d) { }
            public void onPeriodicPersistenceRequested(Download d) { }
            public void onTaskFinished(ManagedDownloadTask task) { done.countDown(); }
        };
    }
    private static void await(BooleanSupplier check, int seconds) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < end) { if (check.getAsBoolean()) return; Thread.sleep(100); }
        fail("Timed out waiting for local torrent state");
    }
    private static byte[] metadata(byte[] data) throws Exception {
        ByteArrayOutputStream hashes = new ByteArrayOutputStream();
        MessageDigest sha = MessageDigest.getInstance("SHA-1");
        for (int i = 0; i < data.length; i += 16384) {
            sha.update(data, i, Math.min(16384, data.length - i)); hashes.write(sha.digest());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("d4:infod6:lengthi" + data.length + "e4:name11:fixture.mp412:piece lengthi16384e6:pieces" + hashes.size() + ":").getBytes(StandardCharsets.US_ASCII));
        out.write(hashes.toByteArray()); out.write("ee".getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }
}
