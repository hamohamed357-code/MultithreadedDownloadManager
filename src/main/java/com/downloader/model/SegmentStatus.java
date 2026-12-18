package com.downloader.model;

/**
 * Status of an individual byte-range segment in a download.
 */
public enum SegmentStatus {
    PENDING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}
