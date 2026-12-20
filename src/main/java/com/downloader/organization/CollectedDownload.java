package com.downloader.organization;

/** An approved link and its organization options, prepared before queueing. */
public record CollectedDownload(String url, String fileName, String destination, int threads,
                                String category, String packageId, String packageName, boolean allowDuplicate,
                                int priority, long notBeforeEpochMs) {
    public CollectedDownload(String url, String fileName, String destination, int threads, String category,
                             String packageId, String packageName, boolean allowDuplicate) {
        this(url, fileName, destination, threads, category, packageId, packageName, allowDuplicate, 1, 0);
    }
}
