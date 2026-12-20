package com.downloader.engine;

import com.downloader.manager.DownloadManager;
import com.downloader.model.DownloadStatus;
import com.downloader.persistence.*;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in local benchmark. Run with -Ddownload.benchmark=true -Dtest=HttpConcurrencyBenchmarkTest. */
@EnabledIfSystemProperty(named = "download.benchmark", matches = "true")
class HttpConcurrencyBenchmarkTest {
    @TempDir Path dir;
    @Test void measureRequestedConnectionCounts() throws Exception {
        byte[] data = new byte[32 * 1024 * 1024]; new Random(7).nextBytes(data);
        StringBuilder csv = new StringBuilder("requested,peak_workers,seconds,MiB_per_second,heap_MiB\n");
        try (TestHttpServer server = new TestHttpServer()) {
            server.addRangeEndpoint("/benchmark.bin", data, "\"benchmark\"", null, 1, 65536, null); server.start();
            var manager = new DownloadManager(new HttpDownloadClient(), new DownloadStateManager(dir.resolve("downloads.json")),
                    new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier());
            try {
                var settings = manager.getSettings(); settings.setMaxHttpConnections(32); settings.setMaxConnectionsPerHost(32);
                manager.updateSettings(settings);
                for (int requested : new int[]{1, 4, 8, 16, 32}) {
                    long start = System.nanoTime();
                    var d = manager.addDownload(server.url("/benchmark.bin"), "test-" + requested + ".bin", dir.toString(), requested);
                    int peak = 0;
                    while (!d.getStatus().isTerminal() && d.getStatus() != DownloadStatus.FAILED) {
                        peak = Math.max(peak, d.getActiveThreadCount());
                        if (System.nanoTime() - start > 120_000_000_000L) fail("Benchmark timed out");
                        Thread.sleep(10);
                    }
                    assertEquals(DownloadStatus.COMPLETED, d.getStatus(), d.getErrorMessage());
                    double seconds = (System.nanoTime() - start) / 1e9;
                    Runtime runtime = Runtime.getRuntime();
                    csv.append(String.format(java.util.Locale.ROOT, "%d,%d,%.3f,%.2f,%.1f%n", requested, peak, seconds,
                            32 / seconds, (runtime.totalMemory() - runtime.freeMemory()) / 1048576.0));
                }
            } finally { manager.shutdown(); }
        }
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target", "http-concurrency-benchmark.csv"), csv);
        System.out.println(csv);
    }
}
