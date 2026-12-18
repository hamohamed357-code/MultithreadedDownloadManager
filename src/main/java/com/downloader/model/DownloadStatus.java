package com.downloader.model;

/**
 * Lifecycle status of a download task.
 */
public enum DownloadStatus {
    QUEUED("Queued"),
    CONNECTING("Connecting"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    RETRYING("Retrying"),
    VERIFYING("Verifying"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    private final String displayName;

    DownloadStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean isActive() {
        return this == CONNECTING || this == DOWNLOADING || this == RETRYING || this == VERIFYING;
    }

    public boolean canStart() {
        return this == QUEUED || this == FAILED;
    }

    public boolean canPause() {
        return this == CONNECTING || this == DOWNLOADING || this == RETRYING || this == QUEUED;
    }

    public boolean canResume() {
        return this == PAUSED || this == FAILED;
    }

    public boolean canCancel() {
        return this == QUEUED || this == CONNECTING || this == DOWNLOADING || this == PAUSED || this == RETRYING;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
