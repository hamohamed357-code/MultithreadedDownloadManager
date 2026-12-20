package com.downloader.organization;

import com.downloader.engine.torrent.TorrentSources;
import com.downloader.util.FileNameUtils;
import java.net.URI;
import java.util.List;
import java.util.Locale;

public final class DownloadOrganization {
    public static final List<String> CATEGORIES = List.of("Video", "Audio", "Images", "Documents", "Archives", "Software", "Torrents", "Other");
    private DownloadOrganization() { }

    public static String category(String url, String name, List<CategoryRule> rules) {
        CategoryRule matched = matchingRule(url, name, rules);
        if (matched != null) return matched.category().trim();
        String ext = extension(name);
        if (TorrentSources.isMagnet(url) || ext.equals("torrent")) return "Torrents";
        return switch (ext) {
            case "mp4", "mkv", "avi", "mov", "webm", "m4v", "mpeg", "mpg" -> "Video";
            case "mp3", "flac", "wav", "aac", "m4a", "ogg", "opus" -> "Audio";
            case "jpg", "jpeg", "png", "gif", "webp", "svg", "bmp", "heic" -> "Images";
            case "pdf", "doc", "docx", "txt", "epub", "xlsx", "pptx", "csv" -> "Documents";
            case "zip", "rar", "7z", "tar", "gz", "bz2", "xz" -> "Archives";
            case "exe", "msi", "dmg", "iso", "deb", "rpm", "apk", "appimage" -> "Software";
            default -> "Other";
        };
    }
    public static String destination(String url, String name, List<CategoryRule> rules, String fallback) {
        CategoryRule rule = matchingRule(url, name, rules);
        return rule != null && rule.destination() != null && !rule.destination().isBlank()
                ? rule.destination().trim() : fallback;
    }
    private static CategoryRule matchingRule(String url, String name, List<CategoryRule> rules) {
        String host = "";
        try { if (URI.create(url).getHost() != null) host = URI.create(url).getHost().toLowerCase(Locale.ROOT); }
        catch (RuntimeException ignored) { }
        String ext = extension(name);
        for (CategoryRule rule : rules == null ? List.<CategoryRule>of() : rules) {
            if (rule == null || rule.category() == null || rule.category().isBlank()) continue;
            String suffix = clean(rule.hostSuffix()).replaceFirst("^\\.", "");
            String extensions = clean(rule.extensions());
            if (suffix.isEmpty() && extensions.isEmpty()) continue;
            boolean hostMatches = suffix.isEmpty() || host.equals(suffix) || host.endsWith("." + suffix);
            boolean extMatches = extensions.isEmpty() || java.util.Arrays.stream(extensions.split("[,;\\s]+"))
                    .map(s -> s.replaceFirst("^\\.", "")).anyMatch(ext::equals);
            if (hostMatches && extMatches) return rule;
        }
        return null;
    }
    private static String clean(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }
    public static String extension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot <= 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
    /** Tokens are name (without extension), ext, host and index. */
    public static String name(String original, String url, int index, String template) {
        String safe = FileNameUtils.sanitizeFileName(original == null ? "download" : original);
        if (safe.isBlank()) safe = "download";
        if (template == null || template.isBlank() || template.equals("{original}")) return safe;
        String ext = extension(safe);
        String base = ext.isEmpty() ? safe : safe.substring(0, safe.length() - ext.length() - 1);
        String host = "";
        try { if (URI.create(url).getHost() != null) host = URI.create(url).getHost(); } catch (RuntimeException ignored) { }
        String result = template.replace("{original}", safe).replace("{name}", base).replace("{ext}", ext)
                .replace("{host}", host).replace("{index}", String.format(Locale.ROOT, "%03d", index));
        result = FileNameUtils.sanitizeFileName(result);
        return result.isBlank() ? safe : result;
    }
}
