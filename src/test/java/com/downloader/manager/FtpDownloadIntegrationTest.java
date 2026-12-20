package com.downloader.manager;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.ftp.FtpSource;
import com.downloader.model.*;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class FtpDownloadIntegrationTest {
    @TempDir Path dir;
    private DownloadManager manager() {
        return new DownloadManager(new HttpDownloadClient(),
                new SqliteDownloadStateManager(dir.resolve("state.sqlite"), dir.resolve("legacy.json")),
                new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
    }
    private static void await(Download d, DownloadStatus status) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        while (d.getStatus() != status && System.nanoTime() < end) {
            if (d.getStatus() == DownloadStatus.FAILED && status != DownloadStatus.FAILED) fail(d.getErrorMessage());
            Thread.sleep(20);
        }
        assertEquals(status, d.getStatus(), d.getErrorMessage());
    }

    @Test void acceptsAnonymousFileUrls() {
        assertEquals(2121, FtpSource.parse("ftp://localhost:2121/files/a.bin").port());
        assertThrows(IllegalArgumentException.class, () -> FtpSource.parse("ftp://user@example.org/file"));
        assertThrows(IllegalArgumentException.class, () -> FtpSource.parse("ftp://example.org/folder/"));
    }

    @Test void downloadsPausesAndResumes() throws Exception {
        byte[] bytes = new byte[1024 * 1024]; new Random(17).nextBytes(bytes);
        try (var server = new Fixture(bytes)) {
            var m = manager();
            try {
                m.initialize();
                Download d = m.addFtpDownload(server.url(), "file.bin", dir.toString(), null);
                long end = System.nanoTime() + 10_000_000_000L;
                while (d.getDownloadedSize() < 32768 && System.nanoTime() < end) Thread.sleep(10);
                assertTrue(d.getDownloadedSize() >= 32768, d.getErrorMessage());
                m.pauseDownload(d.getId()); await(d, DownloadStatus.PAUSED);
                long offset = d.getDownloadedSize(); assertTrue(offset > 0 && offset < bytes.length);
                m.resumeDownload(d.getId()); await(d, DownloadStatus.COMPLETED);
                assertEquals(offset, server.restart.get());
                assertArrayEquals(bytes, Files.readAllBytes(Path.of(d.getTargetFilePath())));
            } finally { m.shutdown(); }
        }
    }

    @Test void refusesChangedFileOnResume() throws Exception {
        byte[] bytes = new byte[65536];
        try (var server = new Fixture(bytes)) {
            var m = manager();
            try {
                m.initialize();
                Download d = m.addFtpDownload(server.url(), "file.bin", dir.toString(), null);
                long end = System.nanoTime() + 10_000_000_000L;
                while (d.getDownloadedSize() < 8192 && System.nanoTime() < end) Thread.sleep(5);
                m.pauseDownload(d.getId()); await(d, DownloadStatus.PAUSED);
                server.modified = "20250102000000";
                long offset = d.getDownloadedSize();
                m.resumeDownload(d.getId()); await(d, DownloadStatus.FAILED);
                assertEquals(offset, Files.size(Path.of(d.getTempFilePath())));
            } finally { m.shutdown(); }
        }
    }

    @Test void resumeDuringPauseCompletionIsNotLost() throws Exception {
        byte[] bytes = new byte[1024 * 1024];
        try (var server = new Fixture(bytes)) {
            var m = manager();
            var paused = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            m.addListener(new DownloadManager.DownloadManagerListener() {
                public void onDownloadUpdated(Download d) {
                    if (d.getStatus() == DownloadStatus.PAUSED) {
                        paused.countDown();
                        try { release.await(10, TimeUnit.SECONDS); }
                        catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                    }
                }
                public void onDownloadListChanged() {}
            });
            try {
                m.initialize();
                Download d = m.addFtpDownload(server.url(), "file.bin", dir.toString(), null);
                long end = System.nanoTime() + 10_000_000_000L;
                while (d.getDownloadedSize() < 8192 && System.nanoTime() < end) Thread.sleep(5);
                assertTrue(d.getDownloadedSize() >= 8192);
                m.pauseDownload(d.getId());
                assertTrue(paused.await(10, TimeUnit.SECONDS));
                m.resumeDownload(d.getId());
                release.countDown();
                await(d, DownloadStatus.COMPLETED);
            } finally { release.countDown(); m.shutdown(); }
        }
    }

    private static final class Fixture implements AutoCloseable {
        final byte[] bytes;
        final ServerSocket server;
        final ExecutorService threads = Executors.newCachedThreadPool();
        final AtomicLong restart = new AtomicLong();
        volatile String modified = "20250101000000";
        Fixture(byte[] bytes) throws IOException {
            this.bytes = bytes;
            server = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
            threads.submit(() -> {
                while (!server.isClosed()) {
                    try { Socket socket = server.accept(); threads.submit(() -> serve(socket)); }
                    catch (IOException ignored) { break; }
                }
            });
        }
        String url() { return "ftp://127.0.0.1:" + server.getLocalPort() + "/file.bin"; }
        private void serve(Socket control) {
            ServerSocket passive = null;
            long offset = 0;
            try (control; var reader = new BufferedReader(new InputStreamReader(control.getInputStream(), StandardCharsets.US_ASCII));
                 var writer = new PrintWriter(new OutputStreamWriter(control.getOutputStream(), StandardCharsets.US_ASCII), true)) {
                writer.print("220 Local fixture\r\n"); writer.flush();
                String line;
                while ((line = reader.readLine()) != null) {
                    String command = line.split(" ", 2)[0].toUpperCase(Locale.ROOT);
                    String response;
                    switch (command) {
                        case "USER" -> response = "331 Password required";
                        case "PASS" -> response = "230 Logged in";
                        case "TYPE" -> response = "200 Binary";
                        case "SIZE" -> response = "213 " + bytes.length;
                        case "MDTM" -> response = "213 " + modified;
                        case "PASV" -> {
                            if (passive != null) passive.close();
                            passive = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                            passive.setSoTimeout(5000);
                            int port = passive.getLocalPort();
                            response = "227 Entering Passive Mode (127,0,0,1," + (port / 256) + "," + (port % 256) + ")";
                        }
                        case "REST" -> { offset = Long.parseLong(line.substring(5)); restart.set(offset); response = "350 Restart accepted"; }
                        case "RETR" -> {
                            writer.print("150 Opening data\r\n"); writer.flush();
                            if (passive == null) throw new IOException("No data socket");
                            try (Socket data = passive.accept()) {
                                for (int i = (int) offset; i < bytes.length; i += 4096) {
                                    data.getOutputStream().write(bytes, i, Math.min(4096, bytes.length - i));
                                    Thread.sleep(4);
                                }
                            } catch (IOException ex) { return; }
                            passive.close(); passive = null; offset = 0; response = "226 Transfer complete";
                        }
                        case "QUIT" -> { writer.print("221 Goodbye\r\n"); writer.flush(); return; }
                        default -> response = "502 Not implemented";
                    }
                    writer.print(response + "\r\n"); writer.flush();
                }
            } catch (IOException ignored) {
            } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            finally { if (passive != null) try { passive.close(); } catch (IOException ignored) {} }
        }
        @Override public void close() throws Exception { server.close(); threads.shutdownNow(); }
    }
}
