package com.downloader.model;

import com.downloader.util.AppPaths;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Configurable application settings persisted as JSON.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DownloadSettings {

    public static final int MIN_THREADS = 1;
    public static final int MAX_THREADS = 16;
    public static final int DEFAULT_THREADS = 4;
    public static final int DEFAULT_MAX_SIMULTANEOUS = 3;
    public static final int DEFAULT_MAX_RETRIES = 3;

    private String defaultDownloadDirectory;
    private int defaultThreadCount = DEFAULT_THREADS;
    private int maxSimultaneousDownloads = DEFAULT_MAX_SIMULTANEOUS;
    private int maxRetries = DEFAULT_MAX_RETRIES;
    private boolean keepCompletedDownloadsInList = true;
    private boolean autoResumeOnStartup = false;

    public DownloadSettings() {
        this.defaultDownloadDirectory = AppPaths.getDefaultDownloadDirectory().toString();
    }

    public String getDefaultDownloadDirectory() {
        return defaultDownloadDirectory;
    }

    public void setDefaultDownloadDirectory(String defaultDownloadDirectory) {
        if (defaultDownloadDirectory != null && !defaultDownloadDirectory.isBlank()) {
            this.defaultDownloadDirectory = defaultDownloadDirectory;
        }
    }

    public int getDefaultThreadCount() {
        return defaultThreadCount;
    }

    public void setDefaultThreadCount(int defaultThreadCount) {
        this.defaultThreadCount = Math.max(MIN_THREADS, Math.min(MAX_THREADS, defaultThreadCount));
    }

    public int getMaxSimultaneousDownloads() {
        return maxSimultaneousDownloads;
    }

    public void setMaxSimultaneousDownloads(int maxSimultaneousDownloads) {
        this.maxSimultaneousDownloads = Math.max(1, Math.min(20, maxSimultaneousDownloads));
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = Math.max(0, Math.min(10, maxRetries));
    }

    public boolean isKeepCompletedDownloadsInList() {
        return keepCompletedDownloadsInList;
    }

    public void setKeepCompletedDownloadsInList(boolean keepCompletedDownloadsInList) {
        this.keepCompletedDownloadsInList = keepCompletedDownloadsInList;
    }

    public boolean isAutoResumeOnStartup() {
        return autoResumeOnStartup;
    }

    public void setAutoResumeOnStartup(boolean autoResumeOnStartup) {
        this.autoResumeOnStartup = autoResumeOnStartup;
    }

    public DownloadSettings copy() {
        DownloadSettings copy = new DownloadSettings();
        copy.defaultDownloadDirectory = this.defaultDownloadDirectory;
        copy.defaultThreadCount = this.defaultThreadCount;
        copy.maxSimultaneousDownloads = this.maxSimultaneousDownloads;
        copy.maxRetries = this.maxRetries;
        copy.keepCompletedDownloadsInList = this.keepCompletedDownloadsInList;
        copy.autoResumeOnStartup = this.autoResumeOnStartup;
        return copy;
    }
}
