package com.downloader.model;

import com.downloader.util.AppPaths;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.downloader.organization.CategoryRule;
import com.downloader.organization.DownloadPreset;
import java.util.ArrayList;
import java.util.List;

/**
 * Configurable application settings persisted as JSON.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DownloadSettings {

    public static final int MIN_THREADS = 1;
    public static final int MAX_THREADS = 32;
    public static final int DEFAULT_THREADS = 4;
    public static final int DEFAULT_MAX_SIMULTANEOUS = 3;
    public static final int DEFAULT_MAX_RETRIES = 3;

    private String defaultDownloadDirectory;
    private int defaultThreadCount = DEFAULT_THREADS;
    private int maxSimultaneousDownloads = DEFAULT_MAX_SIMULTANEOUS;
    private int maxRetries = DEFAULT_MAX_RETRIES;
    private boolean keepCompletedDownloadsInList = true;
    private boolean autoResumeOnStartup = false;
    private int torrentSeedMinutes;
    private int torrentUploadKiBps;
    private int torrentGlobalUploadKiBps;
    private int maxActiveTorrents = 3;
    private double torrentSeedRatio;
    public int getTorrentGlobalUploadKiBps() { return torrentGlobalUploadKiBps; }
    public void setTorrentGlobalUploadKiBps(int value) { torrentGlobalUploadKiBps = Math.max(0, Math.min(1048576, value)); }
    public int getMaxActiveTorrents() { return maxActiveTorrents; }
    public void setMaxActiveTorrents(int value) { maxActiveTorrents = Math.max(1, Math.min(20, value)); }
    public double getTorrentSeedRatio() { return torrentSeedRatio; }
    public void setTorrentSeedRatio(double value) { torrentSeedRatio = Double.isFinite(value) ? Math.max(0, Math.min(100, value)) : 0; }
    private int httpDownloadKiBps;
    private int maxHttpConnections = 24;
    private int maxConnectionsPerHost = 8;
    private java.util.List<String> discoveryManifests = new java.util.ArrayList<>();
    private boolean clipboardDetection;
    private boolean darkTheme;
    private int minimumFreeDiskMiB;
    private java.util.Map<String, Integer> hostProfiles = new java.util.LinkedHashMap<>();
    public java.util.Map<String, Integer> getHostProfiles() { return new java.util.LinkedHashMap<>(hostProfiles); }
    public void setHostProfiles(java.util.Map<String, Integer> value) {
        hostProfiles = value == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(value);
    }
    public int getMinimumFreeDiskMiB() { return minimumFreeDiskMiB; }
    public void setMinimumFreeDiskMiB(int value) { minimumFreeDiskMiB = Math.max(0, Math.min(1048576, value)); }
    private List<CategoryRule> categoryRules = new ArrayList<>();
    private List<DownloadPreset> downloadPresets = new ArrayList<>();
    public List<CategoryRule> getCategoryRules() { return new ArrayList<>(categoryRules); }
    public void setCategoryRules(List<CategoryRule> value) { categoryRules = value == null ? new ArrayList<>() : new ArrayList<>(value); }
    public List<DownloadPreset> getDownloadPresets() { return new ArrayList<>(downloadPresets); }
    public void setDownloadPresets(List<DownloadPreset> value) { downloadPresets = value == null ? new ArrayList<>() : new ArrayList<>(value); }
    public boolean isDarkTheme() { return darkTheme; }
    public void setDarkTheme(boolean value) { darkTheme = value; }
    public boolean isClipboardDetection() { return clipboardDetection; }
    public void setClipboardDetection(boolean value) { clipboardDetection = value; }
    public java.util.List<String> getDiscoveryManifests() { return new java.util.ArrayList<>(discoveryManifests); }
    public void setDiscoveryManifests(java.util.List<String> value) {
        discoveryManifests = value == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(value);
    }
    public int getMaxHttpConnections() { return maxHttpConnections; }
    public void setMaxHttpConnections(int value) { maxHttpConnections = Math.max(1, Math.min(256, value)); }
    public int getMaxConnectionsPerHost() { return maxConnectionsPerHost; }
    public void setMaxConnectionsPerHost(int value) { maxConnectionsPerHost = Math.max(1, Math.min(32, value)); }
    public int getHttpDownloadKiBps() { return httpDownloadKiBps; }
    public void setHttpDownloadKiBps(int value) { httpDownloadKiBps = Math.max(0, Math.min(1048576, value)); }

    public int getTorrentSeedMinutes() { return torrentSeedMinutes; }
    public void setTorrentSeedMinutes(int value) { torrentSeedMinutes = Math.max(0, Math.min(1440, value)); }
    public int getTorrentUploadKiBps() { return torrentUploadKiBps; }
    public void setTorrentUploadKiBps(int value) { torrentUploadKiBps = Math.max(0, Math.min(1048576, value)); }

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
        copy.torrentSeedMinutes = torrentSeedMinutes;
        copy.torrentUploadKiBps = torrentUploadKiBps;
        copy.torrentGlobalUploadKiBps = torrentGlobalUploadKiBps;
        copy.maxActiveTorrents = maxActiveTorrents;
        copy.torrentSeedRatio = torrentSeedRatio;
        copy.httpDownloadKiBps = httpDownloadKiBps;
        copy.maxHttpConnections = maxHttpConnections;
        copy.maxConnectionsPerHost = maxConnectionsPerHost;
        copy.discoveryManifests = new java.util.ArrayList<>(discoveryManifests);
        copy.clipboardDetection = clipboardDetection;
        copy.darkTheme = darkTheme;
        copy.minimumFreeDiskMiB = minimumFreeDiskMiB;
        copy.hostProfiles = getHostProfiles();
        copy.categoryRules = getCategoryRules();
        copy.downloadPresets = getDownloadPresets();
        return copy;
    }
}
