package com.downloader.model;

public record TorrentPeer(String client, float progress, int downloadBytesPerSecond, int uploadBytesPerSecond) { }
