package com.downloader.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persistent and runtime model representing a single download task and its segments.
 * Uses lock-free atomic reads for hot-path progress fields so the Swing EDT never stalls.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Download {

    private volatile String id;
    private volatile String url;
    private volatile String fileName;
    private volatile String destinationDirectory;
    private volatile String targetFilePath;
    private volatile String tempFilePath;
    private volatile long totalSize = -1L;
    private final AtomicLong downloadedSize = new AtomicLong(0L);
    private volatile int threadCount = 4;
    private volatile boolean rangeSupported = false;
    private volatile DownloadStatus status = DownloadStatus.QUEUED;
    private volatile List<DownloadSegment> segments = new ArrayList<>();
    private volatile String eTag;
    private volatile String lastModified;
    private volatile String sha256Checksum;
    private volatile String expectedSha256;
    private volatile String verificationMessage;
    private volatile String errorMessage;
    private volatile long createdAtEpochMs;
    private volatile long completedAtEpochMs;

    @JsonIgnore
    private volatile int activeThreadCount = 0;

    @JsonIgnore
    private volatile double currentSpeedBytesPerSec = 0.0;

    @JsonIgnore
    private volatile long estimatedRemainingSeconds = -1L;

    public Download() {
        this.id = UUID.randomUUID().toString();
        this.createdAtEpochMs = System.currentTimeMillis();
    }

    public Download(String url, String fileName, String destinationDirectory, int threadCount) {
        this();
        this.url = url;
        this.fileName = fileName;
        this.destinationDirectory = destinationDirectory;
        this.threadCount = Math.max(1, Math.min(16, threadCount));
        Path target = Paths.get(destinationDirectory, fileName);
        this.targetFilePath = target.toString();
        this.tempFilePath = target.toString() + ".part";
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getDestinationDirectory() {
        return destinationDirectory;
    }

    public void setDestinationDirectory(String destinationDirectory) {
        this.destinationDirectory = destinationDirectory;
    }

    public String getTargetFilePath() {
        return targetFilePath;
    }

    public void setTargetFilePath(String targetFilePath) {
        this.targetFilePath = targetFilePath;
    }

    public String getTempFilePath() {
        return tempFilePath;
    }

    public void setTempFilePath(String tempFilePath) {
        this.tempFilePath = tempFilePath;
    }

    public long getTotalSize() {
        return totalSize;
    }

    public void setTotalSize(long totalSize) {
        this.totalSize = totalSize;
    }

    public long getDownloadedSize() {
        return downloadedSize.get();
    }

    public void setDownloadedSize(long value) {
        this.downloadedSize.set(Math.max(0L, value));
    }

    public void addDownloadedBytes(long delta) {
        if (delta > 0) {
            this.downloadedSize.addAndGet(delta);
        }
    }

    public long recalculateDownloadedSize() {
        List<DownloadSegment> segs = this.segments;
        if (segs == null || segs.isEmpty()) {
            return downloadedSize.get();
        }
        long sum = 0L;
        for (DownloadSegment segment : segs) {
            sum += segment.getDownloadedBytes();
        }
        this.downloadedSize.set(sum);
        return sum;
    }

    public int getThreadCount() {
        return threadCount;
    }

    public void setThreadCount(int threadCount) {
        this.threadCount = Math.max(1, Math.min(16, threadCount));
    }

    public boolean isRangeSupported() {
        return rangeSupported;
    }

    public void setRangeSupported(boolean rangeSupported) {
        this.rangeSupported = rangeSupported;
    }

    public DownloadStatus getStatus() {
        return status;
    }

    public void setStatus(DownloadStatus status) {
        this.status = status;
    }

    public List<DownloadSegment> getSegments() {
        return segments;
    }

    public void setSegments(List<DownloadSegment> segments) {
        this.segments = segments != null ? Collections.unmodifiableList(new ArrayList<>(segments)) : List.of();
    }

    @JsonIgnore
    public List<DownloadSegment> getSegmentsSnapshot() {
        List<DownloadSegment> segs = this.segments;
        return segs != null ? segs : List.of();
    }

    public String geteTag() {
        return eTag;
    }

    public void seteTag(String eTag) {
        this.eTag = eTag;
    }

    public String getLastModified() {
        return lastModified;
    }

    public void setLastModified(String lastModified) {
        this.lastModified = lastModified;
    }

    public String getSha256Checksum() {
        return sha256Checksum;
    }

    public void setSha256Checksum(String sha256Checksum) {
        this.sha256Checksum = sha256Checksum;
    }

    public String getExpectedSha256() {
        return expectedSha256;
    }

    public void setExpectedSha256(String expectedSha256) {
        this.expectedSha256 = expectedSha256;
    }

    public String getVerificationMessage() {
        return verificationMessage;
    }

    public void setVerificationMessage(String verificationMessage) {
        this.verificationMessage = verificationMessage;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public long getCreatedAtEpochMs() {
        return createdAtEpochMs;
    }

    public void setCreatedAtEpochMs(long createdAtEpochMs) {
        this.createdAtEpochMs = createdAtEpochMs;
    }

    public long getCompletedAtEpochMs() {
        return completedAtEpochMs;
    }

    public void setCompletedAtEpochMs(long completedAtEpochMs) {
        this.completedAtEpochMs = completedAtEpochMs;
    }

    @JsonIgnore
    public int getActiveThreadCount() {
        return activeThreadCount;
    }

    @JsonIgnore
    public void setActiveThreadCount(int activeThreadCount) {
        this.activeThreadCount = Math.max(0, activeThreadCount);
    }

    @JsonIgnore
    public double getCurrentSpeedBytesPerSec() {
        return currentSpeedBytesPerSec;
    }

    @JsonIgnore
    public void setCurrentSpeedBytesPerSec(double currentSpeedBytesPerSec) {
        this.currentSpeedBytesPerSec = Math.max(0.0, currentSpeedBytesPerSec);
    }

    @JsonIgnore
    public long getEstimatedRemainingSeconds() {
        return estimatedRemainingSeconds;
    }

    @JsonIgnore
    public void setEstimatedRemainingSeconds(long estimatedRemainingSeconds) {
        this.estimatedRemainingSeconds = estimatedRemainingSeconds;
    }

    @JsonIgnore
    public double getProgressPercentage() {
        if (status == DownloadStatus.COMPLETED) {
            return 100.0;
        }
        long total = totalSize;
        if (total <= 0) {
            return 0.0;
        }
        double pct = (downloadedSize.get() * 100.0) / total;
        return Math.max(0.0, Math.min(100.0, pct));
    }

    /**
     * Creates a snapshot for JSON persistence without holding locks during file I/O.
     */
    public Download snapshotForPersistence() {
        Download copy = new Download();
        copy.id = this.id;
        copy.url = this.url;
        copy.fileName = this.fileName;
        copy.destinationDirectory = this.destinationDirectory;
        copy.targetFilePath = this.targetFilePath;
        copy.tempFilePath = this.tempFilePath;
        copy.totalSize = this.totalSize;
        copy.downloadedSize.set(this.downloadedSize.get());
        copy.threadCount = this.threadCount;
        copy.rangeSupported = this.rangeSupported;
        copy.status = this.status;
        copy.eTag = this.eTag;
        copy.lastModified = this.lastModified;
        copy.sha256Checksum = this.sha256Checksum;
        copy.expectedSha256 = this.expectedSha256;
        copy.verificationMessage = this.verificationMessage;
        copy.errorMessage = this.errorMessage;
        copy.createdAtEpochMs = this.createdAtEpochMs;
        copy.completedAtEpochMs = this.completedAtEpochMs;
        List<DownloadSegment> currentSegs = this.segments;
        List<DownloadSegment> segCopies = new ArrayList<>(currentSegs.size());
        for (DownloadSegment segment : currentSegs) {
            segCopies.add(segment.copy());
        }
        copy.segments = segCopies;
        return copy;
    }
}
