package com.downloader.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Represents a contiguous byte-range segment of a download.
 * Uses lock-free atomic counters for high-throughput multi-threaded updates.
 */
public class DownloadSegment {

    private volatile int index;
    private volatile long startByte;
    private volatile long endByte; // inclusive; -1 indicates unknown length single-stream download
    private final AtomicLong downloadedBytes = new AtomicLong(0L);
    private volatile SegmentStatus status = SegmentStatus.PENDING;
    private final AtomicInteger retryCount = new AtomicInteger(0);

    public DownloadSegment() {
    }

    public DownloadSegment(int index, long startByte, long endByte) {
        this.index = index;
        this.startByte = startByte;
        this.endByte = endByte;
    }

    public int getIndex() {
        return index;
    }

    public void setIndex(int index) {
        this.index = index;
    }

    public long getStartByte() {
        return startByte;
    }

    public void setStartByte(long startByte) {
        this.startByte = startByte;
    }

    public long getEndByte() {
        return endByte;
    }

    public void setEndByte(long endByte) {
        this.endByte = endByte;
    }

    public long getDownloadedBytes() {
        return downloadedBytes.get();
    }

    public void setDownloadedBytes(long value) {
        this.downloadedBytes.set(Math.max(0L, value));
    }

    public void addDownloadedBytes(long delta) {
        if (delta > 0) {
            this.downloadedBytes.addAndGet(delta);
        }
    }

    public SegmentStatus getStatus() {
        return status;
    }

    public void setStatus(SegmentStatus status) {
        this.status = status;
    }

    public int getRetryCount() {
        return retryCount.get();
    }

    public void setRetryCount(int value) {
        this.retryCount.set(Math.max(0, value));
    }

    public int incrementRetryCount() {
        return this.retryCount.incrementAndGet();
    }

    @JsonIgnore
    public long getExpectedLength() {
        long end = endByte;
        if (end < 0) {
            return -1L;
        }
        return (end - startByte) + 1L;
    }

    @JsonIgnore
    public long getCurrentStartByte() {
        return startByte + downloadedBytes.get();
    }

    @JsonIgnore
    public long getRemainingBytes() {
        long end = endByte;
        if (end < 0) {
            return -1L;
        }
        long remaining = ((end - startByte) + 1L) - downloadedBytes.get();
        return Math.max(0L, remaining);
    }

    @JsonIgnore
    public boolean isComplete() {
        if (status == SegmentStatus.COMPLETED) {
            return true;
        }
        long end = endByte;
        if (end >= 0) {
            return downloadedBytes.get() >= ((end - startByte) + 1L);
        }
        return false;
    }

    public DownloadSegment copy() {
        DownloadSegment copy = new DownloadSegment(index, startByte, endByte);
        copy.setDownloadedBytes(this.downloadedBytes.get());
        copy.setStatus(this.status);
        copy.setRetryCount(this.retryCount.get());
        return copy;
    }
}
