package com.downloader.util;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilities for extracting, sanitizing, and resolving downloaded file names.
 */
public final class FileNameUtils {

    private static final Pattern DISPOSITION_EXT_PATTERN =
            Pattern.compile("filename\\*\\s*=\\s*([^;]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DISPOSITION_PATTERN =
            Pattern.compile("filename\\s*=\\s*\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE);
    private static final Pattern INVALID_FILENAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    private FileNameUtils() {
    }

    /**
     * Resolves a safe file name from HTTP Content-Disposition header or the URL path.
     */
    public static String resolveFileName(String urlString, String contentDisposition) {
        String candidate = extractFromContentDisposition(contentDisposition);
        if (candidate == null || candidate.isBlank()) {
            candidate = extractFromUrl(urlString);
        }
        String sanitized = sanitizeFileName(candidate);
        if (sanitized.isBlank()) {
            return "download.bin";
        }
        return sanitized;
    }

    public static String extractFromContentDisposition(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Matcher extMatcher = DISPOSITION_EXT_PATTERN.matcher(header);
        if (extMatcher.find()) {
            String raw = extMatcher.group(1).trim();
            int quoteIdx = raw.indexOf("''");
            if (quoteIdx >= 0 && quoteIdx + 2 < raw.length()) {
                raw = raw.substring(quoteIdx + 2);
            }
            try {
                return URLDecoder.decode(raw, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ignored) {
                return raw;
            }
        }
        Matcher matcher = DISPOSITION_PATTERN.matcher(header);
        if (matcher.find()) {
            String raw = matcher.group(1).trim();
            try {
                return URLDecoder.decode(raw, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ignored) {
                return raw;
            }
        }
        return null;
    }

    public static String extractFromUrl(String urlString) {
        if (urlString == null || urlString.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(urlString.trim());
            String path = uri.getPath();
            if (path == null || path.isBlank() || "/".equals(path)) {
                return null;
            }
            int lastSlash = path.lastIndexOf('/');
            String segment = lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
            if (segment.isBlank()) {
                return null;
            }
            return URLDecoder.decode(segment, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String sanitizeFileName(String name) {
        if (name == null) {
            return "";
        }
        String trimmed = name.trim();
        // Strip any directory components if someone passed a path
        int lastSlash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        if (lastSlash >= 0 && lastSlash + 1 < trimmed.length()) {
            trimmed = trimmed.substring(lastSlash + 1);
        }
        String cleaned = INVALID_FILENAME_CHARS.matcher(trimmed).replaceAll("_").trim();
        while (cleaned.endsWith(".") || cleaned.endsWith(" ")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (".".equals(cleaned) || "..".equals(cleaned)) {
            return "";
        }
        return cleaned;
    }

    /**
     * Generates a non-colliding file path in the given directory if a file (or its .part file) already exists.
     */
    public static Path resolveUniqueTargetPath(Path directory, String desiredFileName) {
        String sanitized = sanitizeFileName(desiredFileName);
        if (sanitized.isBlank()) {
            sanitized = "download.bin";
        }
        Path candidate = directory.resolve(sanitized);
        if (!existsOrPartExists(candidate)) {
            return candidate;
        }

        String baseName = sanitized;
        String extension = "";
        int dotIdx = sanitized.lastIndexOf('.');
        if (dotIdx > 0) {
            baseName = sanitized.substring(0, dotIdx);
            extension = sanitized.substring(dotIdx);
        }

        int counter = 1;
        while (counter < 10_000) {
            String nextName = baseName + " (" + counter + ")" + extension;
            Path nextPath = directory.resolve(nextName);
            if (!existsOrPartExists(nextPath)) {
                return nextPath;
            }
            counter++;
        }
        return directory.resolve(baseName + "-" + System.currentTimeMillis() + extension);
    }

    private static boolean existsOrPartExists(Path targetPath) {
        Path partPath = Path.of(targetPath.toString() + ".part");
        return Files.exists(targetPath) || Files.exists(partPath);
    }
}
