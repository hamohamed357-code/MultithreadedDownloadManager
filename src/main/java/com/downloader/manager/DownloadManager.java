package com.downloader.manager;

import com.downloader.engine.DownloadSplitter;
import com.downloader.engine.DownloadTask;
import com.downloader.engine.ManagedDownloadTask;
import com.downloader.engine.TaskListener;
import com.downloader.engine.ConnectionBudget;
import com.downloader.engine.BandwidthLimiter;
import com.downloader.engine.DiskSpaceBudget;
import com.downloader.engine.HostConnectionProfiles;
import com.downloader.engine.DownloadEngineRegistry;
import com.downloader.engine.torrent.TorrentDownloadTask;
import com.downloader.engine.torrent.TorrentSources;
import com.downloader.engine.torrent.TorrentSession;
import com.downloader.engine.ftp.FtpSource;
import com.downloader.engine.ftp.FtpDownloadTask;
import com.downloader.engine.HttpDownloadClient;
import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadSettings;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.DownloadRepository;
import com.downloader.persistence.SqliteDownloadStateManager;
import com.downloader.util.AppPaths;
import com.downloader.intake.BrowserInbox;
import com.downloader.playback.TorrentPlaybackService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.retry.RetryHandler;
import com.downloader.util.AppLogger;
import com.downloader.util.FileNameUtils;
import com.downloader.verification.FileVerifier;
import com.downloader.organization.CollectedDownload;
import com.downloader.organization.DownloadOrganization;
import com.downloader.organization.LinkCollector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.UUID;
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
public class DownloadManager implements TaskListener {

    private static final Logger LOG = AppLogger.getLogger(DownloadManager.class);

    private final HttpDownloadClient httpClient;
    private final DownloadRepository stateManager;
    private final SettingsManager settingsManager;
    private final ProgressTracker progressTracker;
    private final FileVerifier fileVerifier;
    private final DownloadQueue queue;
    private final ConnectionBudget connectionBudget = new ConnectionBudget(24, 8);
    private final DiskSpaceBudget diskSpaceBudget = new DiskSpaceBudget();
    private final java.util.concurrent.Semaphore seedSlots = new java.util.concurrent.Semaphore(3);
    private final TorrentSession torrentSession = new TorrentSession();
    private final TorrentPlaybackService playback = new TorrentPlaybackService();
    private final BandwidthLimiter bandwidthLimiter;
    private final DownloadEngineRegistry engines = new DownloadEngineRegistry();

    private final Map<String, Download> downloadsById = Collections.synchronizedMap(new LinkedHashMap<>());
    private final java.util.Set<String> deferredResumes = new java.util.HashSet<>();
    private final List<DownloadManagerListener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService taskExecutor;
    private final ScheduledExecutorService persistenceScheduler;
    private final AtomicBoolean dirtyFlag = new AtomicBoolean(false);

    private volatile DownloadSettings settings;
    private volatile long retryBaseDelayMs = 1000L;
    private volatile boolean shuttingDown = false;
    private volatile boolean initialized;

    public DownloadManager() {
        this(new HttpDownloadClient(), new SqliteDownloadStateManager(AppPaths.getDownloadsDatabase(),
                        AppPaths.getDownloadsStateFile()), new SettingsManager(),
                new ProgressTracker(), new FileVerifier());
    }

    public DownloadManager(HttpDownloadClient httpClient,
                           DownloadRepository stateManager,
                           SettingsManager settingsManager,
                           ProgressTracker progressTracker,
                           FileVerifier fileVerifier) {
        this.httpClient = httpClient;
        this.stateManager = stateManager;
        this.settingsManager = settingsManager;
        this.progressTracker = progressTracker;
        this.fileVerifier = fileVerifier;
        this.settings = settingsManager.loadSettings();
        connectionBudget.setLimits(settings.getMaxHttpConnections(), settings.getMaxConnectionsPerHost());
        this.bandwidthLimiter = new BandwidthLimiter(settings.getHttpDownloadKiBps());
        diskSpaceBudget.setMinimumFreeMiB(settings.getMinimumFreeDiskMiB());
        engines.register("HTTP", this::createHttpTask);
        engines.register("FTP", d -> new FtpDownloadTask(d, this, progressTracker, fileVerifier, diskSpaceBudget, bandwidthLimiter));
        engines.register("TORRENT", d -> new TorrentDownloadTask(d, this,
                settings.getTorrentSeedMinutes(), settings.getTorrentUploadKiBps(), seedSlots, torrentSession, playback)
                .withSeedRatio(settings.getTorrentSeedRatio()));
        this.queue = new DownloadQueue(this.settings.getMaxSimultaneousDownloads());
        this.queue.setMaxActiveTorrents(settings.getMaxActiveTorrents());
        torrentSession.setUploadKiBps(settings.getTorrentGlobalUploadKiBps());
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
        this.persistenceScheduler.scheduleWithFixedDelay(this::dispatchQueuedDownloads, 1, 1, TimeUnit.SECONDS);
        this.persistenceScheduler.scheduleWithFixedDelay(this::consumeBrowserInbox, 2, 3, TimeUnit.SECONDS);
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

    public synchronized void updateSettings(DownloadSettings updated) {
        if (updated == null) {
            return;
        }
        DownloadSettings copy = updated.copy();
        copy.setHostProfiles(settings.getHostProfiles());
        this.settings = copy;
        connectionBudget.setLimits(copy.getMaxHttpConnections(), copy.getMaxConnectionsPerHost());
        bandwidthLimiter.setKiBPerSecond(copy.getHttpDownloadKiBps());
        diskSpaceBudget.setMinimumFreeMiB(copy.getMinimumFreeDiskMiB());
        settingsManager.saveSettings(copy);
        queue.setMaxSimultaneousDownloads(copy.getMaxSimultaneousDownloads());
        queue.setMaxActiveTorrents(copy.getMaxActiveTorrents());
        torrentSession.setUploadKiBps(copy.getTorrentGlobalUploadKiBps());
        dispatchQueuedDownloads();
        notifyListChanged();
    }

    public HttpDownloadClient.ProbeResult probeUrl(String url) {
        return httpClient.probe(url);
    }

    public List<TorrentPlaybackService.MediaFile> getPlaybackFiles(String id) { return playback.files(id); }
    public java.net.URI openPlayback(String id, int index) throws IOException { return playback.open(id, index); }
    public java.net.URI openPlaybackPlayer(String id, int index) throws IOException { return playback.openPlayer(id, index); }

    public byte[] fetchMagnetMetadata(String magnetUri, int timeoutSeconds, java.util.function.BooleanSupplier cancelled) throws IOException {
        return torrentSession.fetchMagnet(magnetUri, timeoutSeconds, cancelled);
    }

    private void consumeBrowserInbox() {
        if (!initialized || shuttingDown || !Files.isDirectory(BrowserInbox.directory())) return;
        try (var files = Files.list(BrowserInbox.directory())) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                Path claimed = file.resolveSibling(file.getFileName() + ".processing");
                try {
                    Files.move(file, claimed, StandardCopyOption.ATOMIC_MOVE);
                    BrowserInbox.Link link = new ObjectMapper().readValue(claimed.toFile(), BrowserInbox.Link.class);
                    if (!BrowserInbox.accepts(link.url())) throw new IllegalArgumentException("Unsupported link");
                    if (TorrentSources.isMagnet(link.url())) addTorrent(link.url(), null, "Magnet", null, List.of());
                    else addDownload(link.url(), null, null, settings.getDefaultThreadCount());
                    Files.deleteIfExists(claimed);
                } catch (Exception ex) { LOG.log(Level.WARNING, "Browser intake failed for " + file, ex); }
            }
        } catch (IOException ex) { LOG.log(Level.FINE, "Cannot read browser inbox", ex); }
    }

    /**
     * Loads saved downloads from disk, restores incomplete state safely, and auto-resumes if configured.
     */
    public void initialize() {
        taskExecutor.execute(() -> {
            try { torrentSession.get(); }
            catch (IOException | RuntimeException | LinkageError ex) {
                LOG.log(Level.FINE, "Torrent session warm-up will retry when a torrent is opened", ex);
            }
        });
        List<Download> loaded = stateManager.loadDownloads();
        List<String> autoResumeIds = new ArrayList<>();
        List<String> scheduledIds = new ArrayList<>();

        synchronized (downloadsById) {
            downloadsById.clear();
            for (Download d : loaded) {
                if (!d.hasCategory()) d.setCategory(DownloadOrganization.category(
                        d.getUrl(), d.isTorrent() ? d.getFileName() + ".torrent" : d.getFileName(), settings.getCategoryRules()));
                if (d.getStatus() == DownloadStatus.SEEDING) d.setStatus(DownloadStatus.COMPLETED);
                if (d.getStatus() == DownloadStatus.COMPLETED && !settings.isKeepCompletedDownloadsInList()) {
                    continue;
                }
                boolean scheduled = d.getStatus() == DownloadStatus.QUEUED && d.getNotBeforeEpochMs() > 0;
                if (scheduled) scheduledIds.add(d.getId());
                if (d.getStatus() == DownloadStatus.CONNECTING
                        || d.getStatus() == DownloadStatus.DOWNLOADING
                        || d.getStatus() == DownloadStatus.AWAITING_SELECTION
                        || d.getStatus() == DownloadStatus.RETRYING
                        || d.getStatus() == DownloadStatus.VERIFYING
                        || (d.getStatus() == DownloadStatus.QUEUED && !scheduled)) {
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
        initialized = true;
        scheduledIds.forEach(queue::enqueue);
        dispatchQueuedDownloads();
    }

    public Download addDownload(String url, String desiredFileName, String destinationDir, int threadCount) {
        return addDownload(url, desiredFileName, destinationDir, threadCount, null, null);
    }

    /** Adds a local torrent file or magnet to its own destination folder. */
    public synchronized Download addTorrent(String source, byte[] metadata, String displayName,
                               String destinationDir, List<Integer> selectedFiles) {
        return addTorrent(source, metadata, displayName, destinationDir, selectedFiles, false);
    }

    public synchronized Download addTorrent(String source, byte[] metadata, String displayName,
                               String destinationDir, List<Integer> selectedFiles, boolean selectAfterMetadata) {
        if (metadata == null && !TorrentSources.isMagnet(source)) {
            throw new IllegalArgumentException("A torrent file or valid magnet link is required.");
        }
        if (metadata != null && (metadata.length == 0 || metadata.length > TorrentSources.MAX_METADATA_BYTES)) {
            throw new IllegalArgumentException("Torrent metadata is too large or empty.");
        }
        String fallbackName = metadata == null ? TorrentSources.displayName(source) : null;
        String rawDisplay = displayName != null && !displayName.isBlank() && !"Magnet".equals(displayName)
                ? displayName
                : (fallbackName != null ? fallbackName : (displayName == null || displayName.isBlank() ? "Torrent" : displayName));
        String name = FileNameUtils.sanitizeFileName(rawDisplay);
        String parent = destinationDir == null || destinationDir.isBlank()
                ? settings.getDefaultDownloadDirectory() : destinationDir.trim();
        if (parent.equals(settings.getDefaultDownloadDirectory()))
            parent = DownloadOrganization.destination(source, name + ".torrent", settings.getCategoryRules(), parent);
        Path folder = Paths.get(parent).resolve(name + "-" + UUID.randomUUID().toString().substring(0, 8));
        try { Files.createDirectories(Paths.get(parent)); Files.createDirectory(folder); }
        catch (IOException ex) { throw new IllegalArgumentException("Cannot create torrent destination: " + ex.getMessage(), ex); }
        Download download = new Download();
        download.setSourceType("TORRENT");
        download.setUrl(source);
        download.setFileName(name);
        download.setCategory(DownloadOrganization.category(source, name + ".torrent", settings.getCategoryRules()));
        download.setDestinationDirectory(folder.toString());
        download.setTargetFilePath(folder.toString());
        download.setThreadCount(1);
        download.setTotalSize(computeInitialTorrentSize(metadata, selectedFiles));
        if (metadata != null) download.setTorrentMetadata(Base64.getEncoder().encodeToString(metadata));
        download.setSelectedFiles(selectedFiles);
        download.setTorrentSelectionPending(metadata == null && selectAfterMetadata);
        downloadsById.put(download.getId(), download);
        persistAll();
        queue.enqueue(download.getId());
        notifyListChanged();
        dispatchQueuedDownloads();
        return download;
    }

    private static long computeInitialTorrentSize(byte[] metadata, List<Integer> selectedFiles) {
        if (metadata == null) return -1L;
        try {
            TorrentSources.Description desc = TorrentSources.describe(metadata);
            if (selectedFiles == null || selectedFiles.isEmpty()) return desc.totalSize();
            var wanted = new java.util.HashSet<>(selectedFiles);
            long sum = 0L;
            for (TorrentSources.FileEntry entry : desc.files()) {
                if (wanted.contains(entry.index())) sum += Math.max(0L, entry.size());
            }
            return sum;
        } catch (IOException ex) {
            return -1L;
        }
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
        return addDownload(url, desiredFileName, destinationDir, threadCount, preProbed, expectedSha256, List.of());
    }

    public synchronized Download addDownload(String url, String desiredFileName, String destinationDir, int threadCount,
                                HttpDownloadClient.ProbeResult preProbed, String expectedSha256, List<String> mirrors) {
        return addDownload(url, desiredFileName, destinationDir, threadCount, preProbed, expectedSha256, mirrors, false);
    }

    public synchronized Download addDownload(String url, String desiredFileName, String destinationDir, int threadCount,
                                HttpDownloadClient.ProbeResult preProbed, String expectedSha256, List<String> mirrors,
                                boolean parallelMirrors) {
        return addDownload(url, desiredFileName, destinationDir, threadCount, preProbed, expectedSha256,
                mirrors, parallelMirrors, null, false);
    }

    public synchronized Download addDiscoveryDownload(String url, String fileName, String destinationDir, int threads,
            com.downloader.discovery.DiscoveryLink link, boolean restartIfExpired) {
        return addDownload(url, fileName, destinationDir, threads, null, null, List.of(), false, link, restartIfExpired);
    }

    public synchronized Download addFtpDownload(String url, String fileName, String destinationDir, String expectedSha256) {
        FtpSource.parse(url);
        return addDownload(url, fileName, destinationDir, 1, null, expectedSha256, List.of(), false, null, false, true);
    }

    private Download addDownload(String url, String desiredFileName, String destinationDir, int threadCount,
            HttpDownloadClient.ProbeResult preProbed, String expectedSha256, List<String> mirrors,
            boolean parallelMirrors, com.downloader.discovery.DiscoveryLink discoveryLink, boolean restartIfExpired) {
        return addDownload(url, desiredFileName, destinationDir, threadCount, preProbed, expectedSha256, mirrors,
                parallelMirrors, discoveryLink, restartIfExpired, false);
    }

    private Download addDownload(String url, String desiredFileName, String destinationDir, int threadCount,
            HttpDownloadClient.ProbeResult preProbed, String expectedSha256, List<String> mirrors,
            boolean parallelMirrors, com.downloader.discovery.DiscoveryLink discoveryLink, boolean restartIfExpired, boolean ftp) {
        if (ftp) FtpSource.parse(url); else HttpDownloadClient.validateAndParseUrl(url);
        if (expectedSha256 != null && !expectedSha256.isBlank() && !expectedSha256.matches("(?i)[0-9a-f]{64}"))
            throw new IllegalArgumentException("Expected SHA-256 must contain 64 hexadecimal characters.");
        List<String> checkedMirrors = mirrors == null ? List.of() : mirrors.stream().map(String::trim).filter(s -> !s.isBlank()).distinct().toList();
        for (String mirror : checkedMirrors) HttpDownloadClient.validateAndParseUrl(mirror);
        if (!checkedMirrors.isEmpty() && (expectedSha256 == null || !expectedSha256.matches("(?i)[0-9a-f]{64}")))
            throw new IllegalArgumentException("A trusted SHA-256 is required for mirror downloads.");
        if (parallelMirrors && checkedMirrors.size() > 8)
            throw new IllegalArgumentException("Parallel downloads support up to eight mirrors.");

        String rawName = (desiredFileName != null && !desiredFileName.isBlank())
                ? desiredFileName
                : (preProbed != null && preProbed.getFileName() != null
                ? preProbed.getFileName() : FileNameUtils.resolveFileName(url, null));
        String effectiveDir = (destinationDir != null && !destinationDir.isBlank())
                ? destinationDir.trim()
                : settings.getDefaultDownloadDirectory();
        if (effectiveDir.equals(settings.getDefaultDownloadDirectory()))
            effectiveDir = DownloadOrganization.destination(url, rawName, settings.getCategoryRules(), effectiveDir);
        Path dirPath = Paths.get(effectiveDir);
        try {
            Files.createDirectories(dirPath);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot access or create destination directory: " + e.getMessage(), e);
        }

        Path uniqueTarget = FileNameUtils.resolveUniqueTargetPath(dirPath, rawName);

        int clampedThreads = Math.max(DownloadSettings.MIN_THREADS, Math.min(DownloadSettings.MAX_THREADS, threadCount));
        Download download = new Download(url.trim(), uniqueTarget.getFileName().toString(),
                dirPath.toString(), clampedThreads);
        if (ftp) download.setSourceType("FTP");
        download.setDiscoveryLink(discoveryLink);
        download.setRestartExpiredDiscovery(discoveryLink != null && restartIfExpired);
        download.setCategory(DownloadOrganization.category(url, download.getFileName(), settings.getCategoryRules()));
        download.setMirrors(checkedMirrors);
        download.setParallelMirrors(parallelMirrors && !checkedMirrors.isEmpty());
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
            download.setSegments(DownloadSplitter.splitForTransfer(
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

    public record BatchResult(int added, List<String> skipped) { }

    /** Queue a reviewed batch with organization metadata set before any transfer starts. */
    public synchronized BatchResult addCollectedDownloads(List<CollectedDownload> entries) {
        if (entries == null || entries.size() > LinkCollector.MAX_LINKS)
            throw new IllegalArgumentException("Invalid batch size.");
        var identities = new java.util.HashSet<String>();
        var targets = new java.util.HashSet<Path>();
        var nextNames = new java.util.HashMap<Path, Integer>();
        var packages = new java.util.HashMap<String, String>();
        for (Download d : getDownloadsSnapshot()) {
            identities.add(LinkCollector.identity(d.getUrl()));
            if (d.getTargetFilePath() != null) targets.add(Paths.get(d.getTargetFilePath()).toAbsolutePath().normalize());
            if (!d.getPackageId().isBlank() && !d.getPackageName().isBlank())
                packages.putIfAbsent(d.getPackageName().toLowerCase(java.util.Locale.ROOT), d.getPackageId());
        }
        List<Download> prepared = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (CollectedDownload entry : entries) {
            if (entry == null) continue;
            try {
                String url = entry.url().trim();
                if (!LinkCollector.valid(url)) throw new IllegalArgumentException("Unsupported link");
                String identity = LinkCollector.identity(url);
                if (!entry.allowDuplicate() && identities.contains(identity)) {
                    skipped.add("Duplicate: " + LinkCollector.defaultName(url)); continue;
                }
                String name = FileNameUtils.sanitizeFileName(entry.fileName());
                if (name == null || name.isBlank()) name = LinkCollector.defaultName(url);
                String destination = entry.destination() == null || entry.destination().isBlank()
                        ? settings.getDefaultDownloadDirectory() : entry.destination().trim();
                Path dir = Paths.get(destination);
                Files.createDirectories(dir);
                Download d;
                if (TorrentSources.isMagnet(url)) {
                    Path folder = dir.resolve(name + "-" + UUID.randomUUID().toString().substring(0, 8));
                    Files.createDirectory(folder);
                    d = new Download();
                    d.setSourceType("TORRENT"); d.setUrl(url); d.setFileName(name);
                    d.setDestinationDirectory(folder.toString()); d.setTargetFilePath(folder.toString());
                    d.setThreadCount(1);
                } else {
                    Path base = dir.resolve(name).toAbsolutePath().normalize();
                    Path target = FileNameUtils.resolveUniqueTargetPath(dir, name);
                    int index = nextNames.getOrDefault(base, 1);
                    while (targets.contains(target.toAbsolutePath().normalize())) {
                        target = FileNameUtils.resolveUniqueTargetPath(dir, numberedName(name, index++));
                    }
                    nextNames.put(base, index);
                    d = new Download(url, target.getFileName().toString(), dir.toString(), entry.threads());
                }
                d.setCategory(entry.category() == null || entry.category().isBlank()
                        ? DownloadOrganization.category(url, name, settings.getCategoryRules()) : entry.category());
                String pkg = entry.packageName() == null ? "" : entry.packageName().trim();
                d.setPackageId(pkg.isEmpty() ? "" : packages.computeIfAbsent(pkg.toLowerCase(java.util.Locale.ROOT),
                        key -> entry.packageId() == null || entry.packageId().isBlank() ? UUID.randomUUID().toString() : entry.packageId()));
                d.setPackageName(pkg);
                d.setPriority(entry.priority());
                d.setNotBeforeEpochMs(entry.notBeforeEpochMs());
                targets.add(Paths.get(d.getTargetFilePath()).toAbsolutePath().normalize());
                identities.add(identity);
                downloadsById.put(d.getId(), d); prepared.add(d);
            } catch (IOException | RuntimeException ex) {
                skipped.add((entry.fileName() == null ? "Link" : entry.fileName()) + ": " + ex.getMessage());
            }
        }
        if (!prepared.isEmpty()) {
            persistAll();
            for (Download d : prepared) queue.enqueue(d.getId());
            notifyListChanged();
            dispatchQueuedDownloads();
        }
        return new BatchResult(prepared.size(), List.copyOf(skipped));
    }

    private static String numberedName(String name, int index) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) + " (" + index + ")" + name.substring(dot)
                : name + " (" + index + ")";
    }

    /** Change list organization without moving or modifying downloaded files. */
    public void organizeDownloads(List<String> ids, String category, String packageName) {
        if (ids == null) return;
        String name = packageName == null ? null : packageName.trim();
        String packageId = name == null || name.isEmpty() ? "" : getDownloadsSnapshot().stream()
                .filter(d -> name.equalsIgnoreCase(d.getPackageName()) && !d.getPackageId().isBlank())
                .map(Download::getPackageId).findFirst().orElseGet(() -> UUID.randomUUID().toString());
        for (String id : ids) {
            Download d = downloadsById.get(id);
            if (d == null) continue;
            if (category != null && !category.isBlank()) d.setCategory(category);
            if (name != null) { d.setPackageName(name); d.setPackageId(packageId); }
            notifyDownloadUpdated(d);
        }
        persistAllAsync();
        notifyListChanged();
    }

    /** Remove selected entries while retaining completed files. */
    public void removeDownloads(List<String> ids) {
        if (ids == null) return;
        for (String id : ids) {
            Download d = downloadsById.get(id);
            if (d == null) continue;
            queue.removePending(id);
            ManagedDownloadTask task = queue.getActiveTask(id);
            if (task != null) task.requestCancel();
            downloadsById.remove(id);
            playback.forget(id);
            progressTracker.unregisterDownload(id);
        }
        persistAllAsync(); notifyListChanged(); dispatchQueuedDownloads();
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

    public void updateScheduling(String id, int priority, long notBeforeEpochMs) {
        if (id == null) return;
        updateScheduling(List.of(id), priority, notBeforeEpochMs);
    }

    /** Apply schedule changes to a group before dispatching any newly eligible work. */
    public synchronized void updateScheduling(List<String> ids, Integer priority, Long notBeforeEpochMs) {
        if (ids == null || (priority == null && notBeforeEpochMs == null)) return;
        for (String id : ids) {
            Download download = downloadsById.get(id);
            if (download == null || (download.getStatus() != DownloadStatus.QUEUED
                    && download.getStatus() != DownloadStatus.PAUSED)) continue;
            if (priority != null) download.setPriority(priority);
            if (notBeforeEpochMs != null) download.setNotBeforeEpochMs(notBeforeEpochMs);
            notifyDownloadUpdated(download);
        }
        persistAllAsync();
        dispatchQueuedDownloads();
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
        ManagedDownloadTask task = queue.getActiveTask(downloadId);
        if (task != null) {
            task.requestPause();
        }
    }

    public synchronized void resumeDownload(String downloadId) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        DownloadStatus status = download.getStatus();
        if (!status.canResume()) {
            return;
        }
        if (queue.isActive(downloadId)) {
            deferredResumes.add(downloadId);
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

    public void pauseDownloads(List<String> ids) {
        if (ids == null) return;
        for (String id : ids) {
            Download d = downloadsById.get(id);
            if (d == null) continue;
            if (d.getStatus() == DownloadStatus.QUEUED) {
                queue.removePending(id); d.setStatus(DownloadStatus.PAUSED);
            } else {
                ManagedDownloadTask task = queue.getActiveTask(id);
                if (task != null) task.requestPause();
            }
        }
        persistAllAsync(); notifyListChanged(); dispatchQueuedDownloads();
    }

    public synchronized void resumeDownloads(List<String> ids) {
        if (ids == null) return;
        for (String id : ids) {
            Download d = downloadsById.get(id);
            if (d == null || !d.getStatus().canResume()) continue;
            if (queue.isActive(id)) { deferredResumes.add(id); continue; }
            d.setErrorMessage(null); d.setStatus(DownloadStatus.QUEUED); queue.enqueue(id);
        }
        persistAllAsync(); notifyListChanged(); dispatchQueuedDownloads();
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
        ManagedDownloadTask task = queue.getActiveTask(downloadId);
        if (task != null) {
            task.requestCancel();
        } else {
            download.setStatus(DownloadStatus.CANCELLED);
            download.setActiveThreadCount(0);
            progressTracker.resetSpeed(download);
            final String tempPath = download.getTempFilePath();
            if (!download.isTorrent() && tempPath != null)
                persistenceScheduler.execute(() -> deleteQuietly(Paths.get(tempPath)));
            persistAllAsync();
            notifyDownloadUpdated(download);
        }
    }

    /**
     * Removes a download from the list. Only deletes downloaded files if explicitly requested.
     */
    public void removeDownload(String downloadId, boolean deleteLocalFiles) {
        removeDownload(downloadId, deleteLocalFiles, false);
    }

    /** Removes a download entry and optionally its local data and source torrent file. */
    public void removeDownload(String downloadId, boolean deleteLocalFiles, boolean deleteTorrentSource) {
        Download download = downloadsById.get(downloadId);
        if (download == null) {
            return;
        }
        queue.removePending(downloadId);
        ManagedDownloadTask activeTask = queue.getActiveTask(downloadId);
        if (activeTask != null) {
            activeTask.requestCancel();
        }

        downloadsById.remove(downloadId);
        playback.forget(downloadId);
        progressTracker.unregisterDownload(downloadId);

        if (deleteLocalFiles || deleteTorrentSource) {
            persistenceScheduler.execute(() -> {
                if (activeTask != null) {
                    try {
                        for (int attempt = 0; attempt < 300 && queue.getActiveTask(downloadId) == activeTask; attempt++)
                            Thread.sleep(100);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (queue.getActiveTask(downloadId) == activeTask) {
                        LOG.warning("Cancelled download did not stop in time; preserving local data for " + downloadId);
                        return;
                    }
                }
                if (deleteLocalFiles) {
                    if (download.isTorrent()) deleteTreeQuietly(pathOrNull(download.getTargetFilePath()));
                    else {
                        deleteQuietly(pathOrNull(download.getTempFilePath()));
                        deleteQuietly(pathOrNull(download.getTargetFilePath()));
                    }
                }
                if (deleteTorrentSource) deleteQuietly(localTorrentSourcePath(download));
            });
        }

        persistAllAsync();
        notifyListChanged();
        dispatchQueuedDownloads();
    }

    private static Path localTorrentSourcePath(Download download) {
        if (download == null || !download.isTorrent()) return null;
        String source = download.getUrl();
        if (source == null || source.isBlank() || TorrentSources.isMagnet(source)
                || source.matches("(?i)^https?://.*") || source.matches("(?i)^ftp://.*")) return null;
        try {
            Path path = source.regionMatches(true, 0, "file:", 0, 5)
                    ? Path.of(java.net.URI.create(source)) : Paths.get(source);
            return path.getFileName() != null && path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".torrent")
                    ? path : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static Path pathOrNull(String value) {
        if (value == null || value.isBlank()) return null;
        try { return Paths.get(value); }
        catch (RuntimeException ex) { return null; }
    }

    private static void deleteTreeQuietly(Path root) {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            deleteQuietly(root);
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(DownloadManager::deleteQuietly);
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Failed to delete download folder: " + root, ex);
        }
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
            playback.forget(id);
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

    public synchronized void dispatchQueuedDownloads() {
        if (shuttingDown) {
            return;
        }
        List<ManagedDownloadTask> tasksToStart = queue.drainReadyTasks(downloadsById::get, this::createTask);
        for (ManagedDownloadTask task : tasksToStart) {
            taskExecutor.submit(task);
        }
    }

    private ManagedDownloadTask createTask(Download download) {
        return engines.create(download);
    }

    private ManagedDownloadTask createHttpTask(Download download) {
        RetryHandler retryHandler = new RetryHandler(settings.getMaxRetries(), retryBaseDelayMs);
        DownloadTask task = new DownloadTask(download, httpClient, retryHandler, progressTracker, fileVerifier, this, connectionBudget, bandwidthLimiter);
        task.setDiskSpaceBudget(diskSpaceBudget);
        task.setInitialConcurrency(settings.getHostProfiles().getOrDefault(HostConnectionProfiles.host(download.getUrl()), 4));
        return task;
    }

    public synchronized void selectTorrentFiles(String id, List<Integer> indices) {
        Download d = downloadsById.get(id);
        boolean canSelectStatus = d != null && (d.getStatus() == DownloadStatus.AWAITING_SELECTION
                || d.getStatus() == DownloadStatus.PAUSED);
        if (d == null || !d.isTorrent() || !d.isTorrentSelectionPending()
                || !canSelectStatus || d.getTorrentFiles().isEmpty() || indices == null || indices.isEmpty())
            throw new IllegalStateException("The torrent is not waiting for file selection.");
        var valid = d.getTorrentFiles().stream().map(f -> f.index()).collect(java.util.stream.Collectors.toSet());
        if (!valid.containsAll(indices)) throw new IllegalArgumentException("Invalid file selection.");
        var wanted = new java.util.HashSet<>(indices);
        long selectedBytes = 0L;
        for (var file : d.getTorrentFiles()) {
            if (wanted.contains(file.index())) selectedBytes += Math.max(0L, file.size());
        }
        d.setSelectedFiles(indices);
        d.setTorrentSelectionPending(false);
        d.setTotalSize(selectedBytes);
        if (d.getStatus() == DownloadStatus.PAUSED) {
            d.setStatus(DownloadStatus.QUEUED);
            queue.enqueue(id);
            persistAllAsync();
            notifyDownloadUpdated(d);
            dispatchQueuedDownloads();
            return;
        }
        persistAllAsync(); notifyDownloadUpdated(d);
    }

    /** Queue a read-only verification of the selected torrent files. */
    public synchronized void recheckTorrent(String id) {
        Download d = downloadsById.get(id);
        if (d == null || !d.isTorrent() || d.isTorrentSelectionPending() || queue.isActive(id)
                || (d.getStatus() != DownloadStatus.COMPLETED && d.getStatus() != DownloadStatus.PAUSED
                && d.getStatus() != DownloadStatus.FAILED))
            throw new IllegalStateException("Stop the torrent before rechecking its files.");
        d.setTorrentRecheck(true);
        d.setErrorMessage(null);
        d.setStatus(DownloadStatus.QUEUED);
        queue.enqueue(id);
        persistAllAsync(); notifyDownloadUpdated(d); dispatchQueuedDownloads();
    }

    public void setDownloadLimit(String id, int kibPerSecond) {
        Download d = downloadsById.get(id);
        if (d == null || d.isTorrent()) return;
        d.setDownloadLimitKiBps(kibPerSecond);
        persistAllAsync(); notifyDownloadUpdated(d);
    }

    @Override
    public void onDownloadUpdated(Download download) {
        progressTracker.refreshMetrics(download);
        notifyDownloadUpdated(download);
        if (download.getStatus() == DownloadStatus.SEEDING) dispatchQueuedDownloads();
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
    public synchronized void onTaskFinished(ManagedDownloadTask task) {
        Download download = task.getDownload();
        queue.markTaskFinished(download.getId(), task);
        if (deferredResumes.remove(download.getId()) && !shuttingDown
                && downloadsById.containsKey(download.getId()) && download.getStatus().canResume()) {
            resumeDownload(download.getId());
            return;
        }
        if (!shuttingDown && task instanceof DownloadTask http && download.getStatus() == DownloadStatus.COMPLETED
                && http.getMeasuredConcurrency() > 0) rememberHostConcurrency(download.getUrl(), http.getMeasuredConcurrency());

        if (!shuttingDown && !download.isTorrent() && downloadsById.containsKey(download.getId())
                && download.getStatus() == DownloadStatus.FAILED && download.isParallelMirrors()) {
            // Retry the primary alone before trying individual mirrors after a mixed-source failure.
            download.setParallelMirrors(false);
            resetForSourceRetry(download);
            return;
        }

        if (!shuttingDown && !download.isTorrent() && downloadsById.containsKey(download.getId())
                && download.getStatus() == DownloadStatus.FAILED && download.getExpectedSha256() != null
                && download.getNextMirror() < download.getMirrors().size()) {
            int next = download.getNextMirror();
            download.setUrl(download.getMirrors().get(next)); download.setNextMirror(next + 1);
            resetForSourceRetry(download);
            return;
        }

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

    private synchronized void rememberHostConcurrency(String url, int count) {
        String host = HostConnectionProfiles.host(url);
        if (host.isEmpty()) return;
        var profiles = settings.getHostProfiles();
        if (java.util.Objects.equals(profiles.get(host), count)) return;
        profiles.remove(host);
        profiles.put(host, count);
        while (profiles.size() > 128) profiles.remove(profiles.keySet().iterator().next());
        settings.setHostProfiles(profiles);
        persistenceScheduler.execute(() -> {
            synchronized (DownloadManager.this) {
                settingsManager.saveSettings(settings.copy());
            }
        });
    }

    private void resetForSourceRetry(Download download) {
        download.setSegments(new ArrayList<>()); download.setDownloadedSize(0); download.setTotalSize(-1);
        download.seteTag(null); download.setLastModified(null); download.setRangeSupported(false);
        download.setErrorMessage(null); download.setStatus(DownloadStatus.QUEUED);
        queue.enqueue(download.getId());
        persistAllAsync(); notifyDownloadUpdated(download); dispatchQueuedDownloads();
    }

    public void persistAllAsync() {
        if (!shuttingDown) {
            dirtyFlag.set(false);
            persistenceScheduler.execute(this::persistAll);
        }
    }

    public void persistAll() {
        try { stateManager.saveDownloads(getDownloadsSnapshot()); }
        catch (RuntimeException ex) {
            dirtyFlag.set(true);
            LOG.log(Level.SEVERE, "Could not persist download state", ex);
        }
    }

    public void shutdown() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        queue.clearPending();

        for (ManagedDownloadTask active : queue.getActiveTasksSnapshot()) {
            active.requestPause();
        }

        taskExecutor.shutdown();
        try {
            if (!taskExecutor.awaitTermination(20, TimeUnit.SECONDS)) {
                taskExecutor.shutdownNow();
                taskExecutor.awaitTermination(5, TimeUnit.SECONDS);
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
        try {
            persistenceScheduler.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        persistAll();
        if (stateManager instanceof AutoCloseable closeable) {
            try { closeable.close(); } catch (Exception ex) {
                LOG.log(Level.WARNING, "Could not close download state repository", ex);
            }
        }
        playback.close();
        try { torrentSession.close(); } catch (RuntimeException | LinkageError ex) {
            LOG.log(Level.WARNING, "Could not close torrent session", ex);
        }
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
        if (path == null) return;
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
