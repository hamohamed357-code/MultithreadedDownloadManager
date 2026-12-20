package com.downloader.intake;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.engine.torrent.TorrentSources;
import com.downloader.util.AppPaths;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

/** File handoff between the browser host and the desktop application. */
public final class BrowserInbox {
    private BrowserInbox() { }
    public static Path directory() { return AppPaths.getAppDataDirectory().resolve("browser-inbox"); }
    public static boolean accepts(String url) {
        if (url == null || url.length() > 65536) return false;
        if (TorrentSources.isMagnet(url)) return true;
        try { HttpDownloadClient.validateAndParseUrl(url); return true; }
        catch (IllegalArgumentException ex) { return false; }
    }
    public static void submit(String url) throws IOException {
        if (!accepts(url)) throw new IllegalArgumentException("Only HTTP, HTTPS and magnet links are supported.");
        Path dir = directory(); Files.createDirectories(dir);
        String id = UUID.randomUUID().toString();
        Path temp = dir.resolve(id + ".tmp"), target = dir.resolve(id + ".json");
        new ObjectMapper().writeValue(temp.toFile(), new Link(url));
        try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ex) { Files.move(temp, target); }
    }
    public record Link(String url) { }
}
