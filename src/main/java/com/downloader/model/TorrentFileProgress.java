package com.downloader.model;

public record TorrentFileProgress(int index, String path, long size, long verifiedBytes, boolean selected) { }
