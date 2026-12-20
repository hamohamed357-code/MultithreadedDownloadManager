package com.downloader.model;

/**
 * Lifecycle status of a download task.
 */
public enum DownloadStatus {
    QUEUED("Queued"),
    CONNECTING("Connecting"),
    AWAITING_SELECTION("Choose files"),
    DOWNLOADING("Downloading"),
    SEEDING("Seeding"),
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
        return this == CONNECTING || this == AWAITING_SELECTION || this == DOWNLOADING || this == RETRYING || this == VERIFYING || this == SEEDING;
    }

    public boolean canStart() {
        return this == QUEUED || this == FAILED;
    }

    public boolean canPause() {
        return this == CONNECTING || this == AWAITING_SELECTION || this == DOWNLOADING || this == RETRYING || this == QUEUED || this == SEEDING;
    }

    public boolean canResume() {
        return this == PAUSED || this == FAILED;
    }

    public boolean canCancel() {
        return this == QUEUED || this == CONNECTING || this == AWAITING_SELECTION || this == DOWNLOADING || this == PAUSED || this == RETRYING || this == SEEDING;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
