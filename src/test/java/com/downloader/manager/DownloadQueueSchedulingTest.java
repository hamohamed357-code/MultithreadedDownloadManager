package com.downloader.manager;

import com.downloader.engine.ManagedDownloadTask;
import com.downloader.model.Download;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DownloadQueueSchedulingTest {
    @Test void torrentCapDoesNotBlockHttpOrCountSeeding() {
        Download first = new Download(), second = new Download(), http = new Download();
        first.setSourceType("TORRENT"); second.setSourceType("TORRENT");
        Map<String, Download> map = Map.of(first.getId(), first, second.getId(), second, http.getId(), http);
        DownloadQueue queue = new DownloadQueue(4);
        queue.setMaxActiveTorrents(1);
        java.util.function.Function<Download, ManagedDownloadTask> factory = d -> new ManagedDownloadTask() {
            public Download getDownload() { return d; }
            public void requestPause() { }
            public void requestCancel() { }
            public void run() { }
        };
        queue.enqueue(first.getId()); queue.enqueue(second.getId()); queue.enqueue(http.getId());
        var started = queue.drainReadyTasks(map::get, factory);
        assertEquals(List.of(first.getId(), http.getId()), started.stream().map(t -> t.getDownload().getId()).toList());
        first.setStatus(com.downloader.model.DownloadStatus.SEEDING);
        assertEquals(second.getId(), queue.drainReadyTasks(map::get, factory).get(0).getDownload().getId());
    }
    @Test void prioritizesReadyDownloadsWithoutBlockingOnFutureSchedules() {
        Download low = new Download(), high = new Download(), later = new Download();
        low.setPriority(0); high.setPriority(2); later.setPriority(2);
        later.setNotBeforeEpochMs(System.currentTimeMillis() + 60000);
        Map<String, Download> map = Map.of(low.getId(), low, high.getId(), high, later.getId(), later);
        DownloadQueue queue = new DownloadQueue(1);
        queue.enqueue(later.getId()); queue.enqueue(low.getId()); queue.enqueue(high.getId());
        var tasks = queue.drainReadyTasks(map::get, d -> new ManagedDownloadTask() {
            public Download getDownload() { return d; }
            public void requestPause() { }
            public void requestCancel() { }
            public void run() { }
        });
        assertEquals(1, tasks.size());
        assertEquals(high.getId(), tasks.get(0).getDownload().getId());
        assertEquals(2, queue.getQueuedCount());
    }
}
