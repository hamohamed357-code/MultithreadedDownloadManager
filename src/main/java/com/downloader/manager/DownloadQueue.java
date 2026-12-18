package com.downloader.manager;

import com.downloader.engine.DownloadTask;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Thread-safe FIFO download queue enforcing the maximum simultaneous downloads limit.
 */
public class DownloadQueue {

    private final Deque<String> pendingQueue = new ArrayDeque<>();
    private final Map<String, DownloadTask> activeTasks = new ConcurrentHashMap<>();
    private volatile int maxSimultaneousDownloads;

    public DownloadQueue(int maxSimultaneousDownloads) {
        this.maxSimultaneousDownloads = Math.max(1, maxSimultaneousDownloads);
    }

    public int getMaxSimultaneousDownloads() {
        return maxSimultaneousDownloads;
    }

    public void setMaxSimultaneousDownloads(int maxSimultaneousDownloads) {
        this.maxSimultaneousDownloads = Math.max(1, maxSimultaneousDownloads);
    }

    public synchronized boolean enqueue(String downloadId) {
        if (downloadId == null || activeTasks.containsKey(downloadId) || pendingQueue.contains(downloadId)) {
            return false;
        }
        pendingQueue.addLast(downloadId);
        return true;
    }

    public synchronized boolean removePending(String downloadId) {
        return pendingQueue.remove(downloadId);
    }

    public synchronized boolean isQueued(String downloadId) {
        return pendingQueue.contains(downloadId);
    }

    public boolean isActive(String downloadId) {
        return activeTasks.containsKey(downloadId);
    }

    public DownloadTask getActiveTask(String downloadId) {
        return activeTasks.get(downloadId);
    }

    public List<DownloadTask> getActiveTasksSnapshot() {
        return new ArrayList<>(activeTasks.values());
    }

    public int getActiveCount() {
        return activeTasks.size();
    }

    public synchronized int getQueuedCount() {
        return pendingQueue.size();
    }

    /**
     * Pops queued download IDs up to the concurrency limit, creates tasks via taskFactory,
     * registers them as active, and returns them to be submitted to an executor.
     */
    public synchronized List<DownloadTask> drainReadyTasks(
            Function<String, Download> downloadLookup,
            Function<Download, DownloadTask> taskFactory) {
        List<DownloadTask> toStart = new ArrayList<>();
        while (activeTasks.size() < maxSimultaneousDownloads && !pendingQueue.isEmpty()) {
            String nextId = pendingQueue.pollFirst();
            if (nextId == null) {
                continue;
            }
            if (activeTasks.containsKey(nextId)) {
                continue;
            }
            Download download = downloadLookup.apply(nextId);
            if (download == null || download.getStatus() != DownloadStatus.QUEUED) {
                continue;
            }
            DownloadTask task = taskFactory.apply(download);
            activeTasks.put(nextId, task);
            toStart.add(task);
        }
        return toStart;
    }

    public void markTaskFinished(String downloadId, DownloadTask task) {
        if (downloadId != null && task != null) {
            activeTasks.remove(downloadId, task);
        }
    }

    public synchronized void clearPending() {
        pendingQueue.clear();
    }
}
