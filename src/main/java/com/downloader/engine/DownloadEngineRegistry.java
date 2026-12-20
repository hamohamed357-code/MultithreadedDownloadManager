package com.downloader.engine;

import com.downloader.model.Download;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Selects a lifecycle adapter by the persisted source type. */
public final class DownloadEngineRegistry {
    private final Map<String, Function<Download, ManagedDownloadTask>> factories = new ConcurrentHashMap<>();
    public void register(String type, Function<Download, ManagedDownloadTask> factory) { factories.put(type, factory); }
    public ManagedDownloadTask create(Download download) {
        var factory = factories.get(download.getSourceType());
        if (factory == null) throw new IllegalArgumentException("Unsupported download type: " + download.getSourceType());
        return factory.apply(download);
    }
}
