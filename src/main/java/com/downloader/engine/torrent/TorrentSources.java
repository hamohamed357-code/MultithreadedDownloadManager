package com.downloader.engine.torrent;

import com.frostwire.jlibtorrent.TorrentInfo;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class TorrentSources {
    public static final long MAX_METADATA_BYTES = 16L * 1024 * 1024;
    private TorrentSources() { }

    public record FileEntry(int index, String path, long size) { }
    public record Description(String name, List<FileEntry> files) {
        public long totalSize() {
            long sum = 0L;
            for (FileEntry file : files) {
                sum += Math.max(0L, file.size());
            }
            return sum;
        }
    }

    public static boolean isMagnet(String value) {
        if (value == null) return false;
        String trimmed = value.trim();
        if (!trimmed.regionMatches(true, 0, "magnet:?", 0, 8)) return false;
        String query = trimmed.substring(8);
        for (String param : query.split("&")) {
            int eq = param.indexOf('=');
            if (eq <= 0) continue;
            String key = param.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (!key.equals("xt") && !key.matches("xt\\.\\d+")) continue;
            String val = decodeComponent(param.substring(eq + 1).trim()).toLowerCase(Locale.ROOT);
            if (val.matches("urn:btih:([a-f0-9]{40}|[a-z2-7]{32})")) return true;
        }
        return false;
    }

    public static String displayName(String magnet) {
        if (!isMagnet(magnet)) return null;
        String query = magnet.trim().substring(8);
        for (String param : query.split("&")) {
            int eq = param.indexOf('=');
            if (eq <= 0) continue;
            String key = param.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            if (!key.equals("dn")) continue;
            String name = decodeComponent(param.substring(eq + 1).trim()).trim();
            if (!name.isEmpty()) return name;
        }
        return null;
    }

    private static String decodeComponent(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return raw;
        }
    }

    public static byte[] readMetadata(Path path) throws IOException {
        long size = Files.size(path);
        if (size <= 0 || size > MAX_METADATA_BYTES) throw new IOException("Torrent metadata must be between 1 byte and 16 MiB.");
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length > MAX_METADATA_BYTES) throw new IOException("Torrent metadata is too large.");
        return bytes;
    }

    public static Description describe(byte[] bytes) throws IOException {
        TorrentRuntime.prepare();
        try {
            TorrentInfo info = new TorrentInfo(bytes);
            if (!info.isValid()) throw new IOException("Invalid torrent metadata.");
            List<FileEntry> files = new ArrayList<>();
            for (int i = 0; i < info.numFiles(); i++) {
                if (!info.files().padFileAt(i)) files.add(new FileEntry(i, info.files().filePath(i), info.files().fileSize(i)));
            }
            return new Description(info.name(), List.copyOf(files));
        } catch (LinkageError | RuntimeException ex) {
            throw new IOException("Unable to load torrent metadata: " + ex.getMessage(), ex);
        }
    }
}
