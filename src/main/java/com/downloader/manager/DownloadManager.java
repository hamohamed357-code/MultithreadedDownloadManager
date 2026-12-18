package com.downloader.manager;

import com.downloader.engine.DownloadSplitter;
import com.downloader.engine.DownloadTask;
import com.downloader.engine.HttpDownloadClient;
import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadSettings;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.retry.RetryHandler;
import com.downloader.util.AppLogger;
import com.downloader.util.FileNameUtils;
import com.downloader.verification.FileVerifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Central thread-safe manager coordinating downloads, queue scheduling,
 * background persistence, batch controls, settings, and UI lifecycle notifications.
 */
public class DownloadManager implements DownloadTask.TaskListener {

    private static final Logger LOG = AppLogger.getLogger(DownloadManager.class);

    private final HttpDownloadClient httpClient;
    private final DownloadStateManager stateManager;
    private final SettingsManager settingsManager;
    private final ProgressTracker progressTracker;
    private final FileVerifier fileVerifier;
    private final DownloadQueue queue;

    private final Map<String, Download> downloadsById = Collections.synchronizedMap(new LinkedHashMap<>());
    private final List<DownloadManagerListener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService taskExecutor;
    private final ScheduledExecutorService persistenceScheduler;
    private final AtomicBoolean dirtyFlag = new AtomicBoolean(false);

    private volatile DownloadSettings settings;
    private volatile long retryBaseDelayMs = 1000L;
    private volatile boolean shuttingDown = false;

    public DownloadManager() {
        this(new HttpDownloadClient(), new DownloadStateManager(), new SettingsManager(),
                new ProgressTracker(), new FileVerifier());
    }

    public DownloadManager(HttpDownloadClient httpClient,
                           DownloadStateManager stateManager,
                           SettingsManager settingsManager,
                           ProgressTracker progressTracker,
                           FileVerifier fileVerifier) {
        this.httpClient = httpClient;
        this.stateManager = stateManager;
        this.settingsManager = settingsManager;
        this.progressTracker = progressTracker;
        this.fileVerifier = fileVerifier;
        this.settings = settingsManager.loadSettings();
        this.queue = new DownloadQueue(this.settings.getMaxSimultaneousDownloads());
        this.taskExecutor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "download-task-runner");
            t.setDaemon(true);
            return t;
        });
        this.persistenceScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "download-state-persister");
            t.setDaemon(true);
            return t;
        });
        this.persistenceScheduler.scheduleWithFixedDelay(() -> {
            if (!shuttingDown && dirtyFlag.compareAndSet(true, false)) {
                persistAll();
            }
        }, 2, 2, TimeUnit.SECONDS);
    }

    public void setRetryBaseDelayMs(long retryBaseDelayMs) {
        this.retryBaseDelayMs = Math.max(10L, retryBaseDelayMs);
    }

    public void addListener(DownloadManagerListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(DownloadManagerListener listener) {
        listeners.remove(listener);
    }

    public DownloadSettings getSettings() {
        return settings.copy();
    }

    public void updateSettings(DownloadSettings updated) {
        if (updated == null) {
            return;
        }
        DownloadSettings copy = updated.copy();
        this.settings = copy;
        settingsManager.saveSettings(copy);
        queue.setMaxSimultaneousDownloads(copy.getMaxSimultaneousDownloads());
        dispatchQueuedDownloads();
        notifyListChanged();
    }

    public HttpDownloadClient.ProbeResult probeUrl(String url) {
        return httpClient.probe(url);
    }

    /**
     * Loads saved downloads from disk, restores incomplete state safely, and auto-resumes if configured.
     */
    public void initialize() {
        List<Download> loaded = stateManager.loadDownloads();
        List<String> autoResumeIds = new ArrayList<>();

        synchronized (downloadsById) {
            downloadsById.clear();
            for (Download d : loaded) {
                if (d.getStatus() == DownloadStatus.COMPLETED && !settings.isKeepCompletedDownloadsInList()) {
                    continue;
                }
                if (d.getStatus() == DownloadStatus.CONNECTING
                        || d.getStatus() == DownloadStatus.DOWNLOADING
                        || d.getStatus() == DownloadStatus.RETRYING
                        || d.getStatus() == DownloadStatus.VERIFYING
                        || d.getStatus() == DownloadStatus.QUEUED) {
                    for (DownloadSegment seg : d.getSegments()) {
                        if (!seg.isComplete() && seg.getStatus() == SegmentStatus.DOWNLOADING) {
                            seg.setStatus(SegmentStatus.PAUSED);
                        }
                    }
                    d.recalculateDownloadedSize();
                    d.setStatus(DownloadStatus.PAUSED);
                }
                d.setActiveThreadCount(0);
                d.setCurrentSpeedBytesPerSec(0.0);
                d.setEstimatedRemainingSeconds(-1L);
                downloadsById.put(d.getId(), d);

                if (settings.isAutoResumeOnStartup() && d.getStatus() == DownloadStatus.PAUSED) {
                    autoResumeIds.add(d.getId());
                }
            }
        }

        stateManager.saveDownloads(getDownloadsSnapshot());
        notifyListChanged();

        for (String id : autoResumeIds) {
            resumeDownload(id);
        }
    }

    public Download addDownload(String url, String desiredFileName, String destinationDir, int threadCount) {
        return addDownload(url, desiredFileName, destinationDir, threadCount, null, null);
    }

    public Download addDownload(String url,
                                String desiredFileName,
                                String destinationDir,
                                int threadCount,
                                HttpDownloadClient.ProbeResult preProbed) {
        return addDownload(url, desiredFileName, destinationDir, threadCount, preProbed, null);
    }

    public Download addDownload(String url,
                                String desiredFileName,
                                String destinationDir,
                                int threadCount,
                                HttpDownloadClient.ProbeResult preProbed,
                                String expectedSha256) {
        HttpDownloadClient.validateAndParseUrl(url);

        String effectiveDir = (destinationDir != null && !destinationDir.isBlank())
                ? destinationDir.trim()
                : settings.getDefaultDownloadDirectory();
        Path dirPath = Paths.get(effectiveDir);
        try {
            Files.createDirectories(dirPath);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot access or create destination directory: " + e.getMessage(), e);
        }

        String rawName = (desiredFileName != null && !desiredFileName.isBlank())
                ? desiredFileName
                : (preProbed != null && preProbed.getFileName() != null
                ? preProbed.getFileName()
                : FileNameUtils.resolveFileName(url, null));
        Path uniqueTarget = FileNameUtils.resolveUniqueTargetPath(dirPath, rawName);

        int clampedThreads = Math.max(1, Math.min(16, threadCount));
        Download download = new Download(url.trim(), uniqueTarget.getFileName().toString(),
                dirPath.toString(), clampedThreads);
        download.setTargetFilePath(uniqueTarget.toString());
        download.setTempFilePath(uniqueTarget.toString() + ".part");
        if (expectedSha256 != null && !expectedSha256.isBlank()) {
            download.setExpectedSha256(expectedSha256.trim().toLowerCase());
        }

        if (preProbed != null && preProbed.isAccessible()) {
            download.setTotalSize(preProbed.getContentLength());
            download.setRangeSupported(preProbed.isRangeSupported());
            download.seteTag(preProbed.getETag());
            download.setLastModified(preProbed.getLastModified());
            download.setSegments(DownloadSplitter.split(
                    preProbed.getContentLength(), clampedThreads, preProbed.isRangeSupported()));
        }

        download.setStatus(DownloadStatus.QUEUED);
        downloadsById.put(download.getId(), download);
        persistAll();
        queue.enqueue(download.getId());
        notifyListChanged();
        dispatchQueuedDownloads();
        return download;
    }

    public void startDownload(String downloadId) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        DownloadStatus status = download.getStatus();
        if (status == DownloadStatus.QUEUED) {
            queue.enqueue(downloadId);
            dispatchQueuedDownloads();
        } else if (status == DownloadStatus.FAILED || status == DownloadStatus.PAUSED) {
            resumeDownload(downloadId);
        }
    }

    public void pauseDownload(String downloadId) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        if (download.getStatus() == DownloadStatus.QUEUED) {
            queue.removePending(downloadId);
            download.setStatus(DownloadStatus.PAUSED);
            persistAllAsync();
            notifyDownloadUpdated(download);
            return;
        }
        DownloadTask task = queue.getActiveTask(downloadId);
        if (task != null) {
            task.requestPause();
        }
    }

    public void resumeDownload(String downloadId) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        DownloadStatus status = download.getStatus();
        if (!status.canResume()) {
            return;
        }
        if (queue.isActive(downloadId)) {
            return;
        }
        download.setErrorMessage(null);
        download.setStatus(DownloadStatus.QUEUED);
        queue.enqueue(downloadId);
        persistAllAsync();
        notifyDownloadUpdated(download);
        dispatchQueuedDownloads();
    }

    public void pauseAll() {
        for (Download d : getDownloadsSnapshot()) {
            if (d.getStatus().canPause()) {
                pauseDownload(d.getId());
            }
        }
    }

    public void resumeAll() {
        for (Download d : getDownloadsSnapshot()) {
            if (d.getStatus() == DownloadStatus.PAUSED) {
                resumeDownload(d.getId());
            }
        }
    }

    public void cancelDownload(String downloadId) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        if (download.getStatus() == DownloadStatus.COMPLETED) {
            return;
        }
        queue.removePending(downloadId);
        DownloadTask task = queue.getActiveTask(downloadId);
        if (task != null) {
            task.requestCancel();
        } else {
            download.setStatus(DownloadStatus.CANCELLED);
            download.setActiveThreadCount(0);
            progressTracker.resetSpeed(download);
            final String tempPath = download.getTempFilePath();
            persistenceScheduler.execute(() -> deleteQuietly(Paths.get(tempPath)));
            persistAllAsync();
            notifyDownloadUpdated(download);
        }
    }

    /**
     * Removes a download from the list. Only deletes downloaded files if explicitly requested.
     */
    public void removeDownload(String downloadId, boolean deleteLocalFiles) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        queue.removePending(downloadId);
        DownloadTask activeTask = queue.getActiveTask(downloadId);
        if (activeTask != null) {
            activeTask.requestCancel();
        }

        downloadsById.remove(downloadId);
        progressTracker.unregisterDownload(downloadId);

        if (deleteLocalFiles) {
            final String temp = download.getTempFilePath();
            final String target = download.getTargetFilePath();
            persistenceScheduler.execute(() -> {
                deleteQuietly(Paths.get(temp));
                deleteQuietly(Paths.get(target));
            });
        }

        persistAllAsync();
        notifyListChanged();
        dispatchQueuedDownloads();
    }

    public int clearCompleted() {
        List<String> toRemove = new ArrayList<>();
        for (Download d : getDownloadsSnapshot()) {
            if (d.getStatus() == DownloadStatus.COMPLETED) {
                toRemove.add(d.getId());
            }
        }
        for (String id : toRemove) {
            downloadsById.remove(id);
            progressTracker.unregisterDownload(id);
        }
        if (!toRemove.isEmpty()) {
            persistAllAsync();
            notifyListChanged();
        }
        return toRemove.size();
    }

    public List<Download> getDownloadsSnapshot() {
        synchronized (downloadsById) {
            return new ArrayList<>(downloadsById.values());
        }
    }

    public Download getDownload(String id) {
        return downloadsById.get(id);
    }

    public double getTotalCurrentSpeed() {
        return progressTracker.getTotalActiveSpeed(getDownloadsSnapshot());
    }

    public int getActiveDownloadCount() {
        int count = 0;
        for (Download d : getDownloadsSnapshot()) {
            if (d.getStatus().isActive()) {
                count++;
            }
        }
        return count;
    }

    public int getCompletedDownloadCount() {
        int count = 0;
        for (Download d : getDownloadsSnapshot()) {
            if (d.getStatus() == DownloadStatus.COMPLETED) {
                count++;
            }
        }
        return count;
    }

    public void dispatchQueuedDownloads() {
        if (shuttingDown) {
            return;
        }
        List<DownloadTask> tasksToStart = queue.drainReadyTasks(downloadsById::get, this::createTask);
        for (DownloadTask task : tasksToStart) {
            taskExecutor.submit(task);
        }
    }

    private DownloadTask createTask(Download download) {
        RetryHandler retryHandler = new RetryHandler(settings.getMaxRetries(), retryBaseDelayMs);
        return new DownloadTask(download, httpClient, retryHandler, progressTracker, fileVerifier, this);
    }

    @Override
    public void onDownloadUpdated(Download download) {
        progressTracker.refreshMetrics(download);
        notifyDownloadUpdated(download);
    }

    @Override
    public void onPersistenceRequested(Download download) {
        persistAllAsync();
    }

    @Override
    public void onPeriodicPersistenceRequested(Download download) {
        dirtyFlag.set(true);
    }

    @Override
    public void onTaskFinished(DownloadTask task) {
        Download download = task.getDownload();
        queue.markTaskFinished(download.getId(), task);

        if (download.getStatus() == DownloadStatus.COMPLETED && !settings.isKeepCompletedDownloadsInList()) {
            downloadsById.remove(download.getId());
            progressTracker.unregisterDownload(download.getId());
            persistAllAsync();
            notifyListChanged();
        } else {
            persistAllAsync();
            notifyDownloadUpdated(download);
        }

        if (!shuttingDown) {
            dispatchQueuedDownloads();
        }
    }

    public void persistAllAsync() {
        if (!shuttingDown) {
            dirtyFlag.set(false);
            persistenceScheduler.execute(this::persistAll);
        }
    }

    public void persistAll() {
        stateManager.saveDownloads(getDownloadsSnapshot());
    }

    public void shutdown() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        queue.clearPending();

        for (DownloadTask active : queue.getActiveTasksSnapshot()) {
            active.requestPause();
        }

        taskExecutor.shutdown();
        try {
            if (!taskExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                taskExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            taskExecutor.shutdownNow();
        }

        for (Download d : getDownloadsSnapshot()) {
            if (d.getStatus().isActive()) {
                d.setStatus(DownloadStatus.PAUSED);
                d.setActiveThreadCount(0);
            }
        }
        persistenceScheduler.shutdownNow();
        persistAll();
    }

    private void notifyDownloadUpdated(Download download) {
        for (DownloadManagerListener listener : listeners) {
            listener.onDownloadUpdated(download);
        }
    }

    private void notifyListChanged() {
        for (DownloadManagerListener listener : listeners) {
            listener.onDownloadListChanged();
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to delete file: " + path, e);
        }
    }

    public interface DownloadManagerListener {
        void onDownloadUpdated(Download download);

        void onDownloadListChanged();
    }
}
