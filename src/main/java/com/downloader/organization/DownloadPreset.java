package com.downloader.organization;

/** Reusable options for a reviewed batch. */
public record DownloadPreset(String name, String destination, int threads, String category,
                             String packageName, String namingTemplate) {
    @Override public String toString() { return name; }
}
