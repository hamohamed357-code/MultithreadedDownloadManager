package com.downloader.organization;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.torrent.TorrentSources;
import com.downloader.util.FileNameUtils;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

/** Parses pasted links, CSV records and explicit numbered sequences without starting transfers. */
public final class LinkCollector {
    public static final int MAX_LINKS = 5000;
    private static final Pattern LINK = Pattern.compile("(?i)(?:https?://|magnet:\\?)(?:(?![,;](?:https?://|magnet:\\?))[^\\s<>\"'])+");
    public record Entry(String url, String name, String category) { }
    private LinkCollector() { }

    public static List<Entry> parse(String text, boolean csv) {
        if (text == null || text.isBlank()) return List.of();
        List<Entry> result = new ArrayList<>();
        if (csv) {
            List<List<String>> rows = csvRows(text);
            int name = -1, category = -1, url = -1;
            if (!rows.isEmpty()) {
                for (int i = 0; i < rows.get(0).size(); i++) {
                    switch (rows.get(0).get(i).trim().toLowerCase(Locale.ROOT)) {
                        case "url", "link" -> url = i;
                        case "name", "filename", "file name" -> name = i;
                        case "category" -> category = i;
                    }
                }
            }
            if (url >= 0) {
                for (int i = 1; i < rows.size(); i++) {
                    var row = rows.get(i);
                    if (url < row.size()) addMatches(result, row.get(url),
                            name >= 0 && name < row.size() ? row.get(name) : "",
                            category >= 0 && category < row.size() ? row.get(category) : "");
                }
                return List.copyOf(result);
            }
        }
        addMatches(result, text, "", "");
        return List.copyOf(result);
    }

    private static void addMatches(List<Entry> result, String text, String name, String category) {
        var matcher = LINK.matcher(text);
        while (matcher.find()) {
            String url = matcher.group().replaceFirst("[.,;!]+$", "");
            while (url.endsWith(")") && url.chars().filter(c -> c == ')').count() > url.chars().filter(c -> c == '(').count())
                url = url.substring(0, url.length() - 1);
            if (!valid(url)) continue;
            if (result.size() >= MAX_LINKS) throw new IllegalArgumentException("A batch can contain up to " + MAX_LINKS + " links.");
            String file = name == null || name.isBlank() ? defaultName(url) : FileNameUtils.sanitizeFileName(name.trim());
            result.add(new Entry(url, file, category == null ? "" : category.trim()));
        }
    }

    public static boolean valid(String url) {
        if (TorrentSources.isMagnet(url)) return true;
        try { HttpDownloadClient.validateAndParseUrl(url); return true; }
        catch (RuntimeException ex) { return false; }
    }
    public static String defaultName(String url) {
        return TorrentSources.isMagnet(url) ? "Torrent" : FileNameUtils.resolveFileName(url, null);
    }

    /** Preserve query strings and path case. Magnet identity is the info hash. */
    public static String identity(String url) {
        if (url == null) return "";
        try {
            URI uri = URI.create(url.trim());
            if (TorrentSources.isMagnet(url)) {
                String hash = Arrays.stream(uri.getRawSchemeSpecificPart().substring(1).split("&"))
                        .filter(p -> p.regionMatches(true, 0, "xt=urn:btih:", 0, 12)).findFirst().orElse("");
                String value = hash.substring("xt=urn:btih:".length()).toUpperCase(Locale.ROOT);
                if (value.length() == 32) {
                    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
                    byte[] bytes = new byte[20];
                    int buffer = 0, bits = 0, index = 0;
                    for (char c : value.toCharArray()) {
                        buffer = (buffer << 5) | alphabet.indexOf(c); bits += 5;
                        if (bits >= 8) { bits -= 8; bytes[index++] = (byte) (buffer >> bits); }
                    }
                    value = java.util.HexFormat.of().formatHex(bytes);
                }
                return "magnet:" + value.toLowerCase(Locale.ROOT);
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            if ((scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443)) port = -1;
            String path = uri.getRawPath();
            return scheme + "://" + (uri.getRawUserInfo() == null ? "" : uri.getRawUserInfo() + "@")
                    + host + (port < 0 ? "" : ":" + port) + (path == null || path.isEmpty() ? "/" : path)
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        } catch (RuntimeException ex) { return url.trim(); }
    }

    public static String sequence(String pattern, int start, int end, int width) {
        if (pattern == null || !pattern.contains("{n}") || start < 0 || end < start
                || (long) end - start + 1 > MAX_LINKS || width < 0 || width > 12)
            throw new IllegalArgumentException("Use {n}, a valid range of up to 5000 numbers, and padding from 0 to 12.");
        StringBuilder text = new StringBuilder();
        for (long n = start; n <= end; n++) {
            String number = Long.toString(n);
            text.append(pattern.replace("{n}", "0".repeat(Math.max(0, width - number.length())) + number)).append('\n');
        }
        return text.toString();
    }

    private static List<List<String>> csvRows(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = !quoted;
            } else if (!quoted && c == ',') { row.add(cell.toString()); cell.setLength(0); }
            else if (!quoted && (c == '\n' || c == '\r')) {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString()); cell.setLength(0); rows.add(row); row = new ArrayList<>();
            } else cell.append(c);
        }
        if (quoted) throw new IllegalArgumentException("The CSV contains an unclosed quoted field.");
        if (cell.length() > 0 || !row.isEmpty()) { row.add(cell.toString()); rows.add(row); }
        return rows;
    }
}
