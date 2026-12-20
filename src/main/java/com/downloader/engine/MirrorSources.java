package com.downloader.engine;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Per-transfer list of compatible range sources. Final content is checked by SHA-256. */
final class MirrorSources {
    private volatile List<String> sources;
    private final Set<String> disabled = ConcurrentHashMap.newKeySet();
    MirrorSources(String primary) { sources = List.of(primary); }
    void setSources(List<String> values) { sources = List.copyOf(values); }
    void disable(String url) { disabled.add(url); }
    int hostCount() { return (int) sources.stream().map(HostConnectionProfiles::host).distinct().count(); }
    String choose(int segmentIndex, Set<String> tried) {
        List<String> current = sources;
        for (int i = 0; i < current.size(); i++) {
            String url = current.get(Math.floorMod(segmentIndex + i, current.size()));
            if (!disabled.contains(url) && !tried.contains(url)) return url;
        }
        return null;
    }
}
