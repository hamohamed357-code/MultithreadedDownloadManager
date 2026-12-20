package com.downloader.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Resolves application data, configuration, log, and default download directories.
 */
public final class AppPaths {

    private static final String APP_FOLDER_NAME = "MultithreadedDownloadManager";

    private AppPaths() {
    }

    /**
     * Returns the dedicated application data directory.
     * On Windows this uses %LOCALAPPDATA%\MultithreadedDownloadManager when available,
     * falling back to ~/.multithreaded-download-manager.
     */
    public static Path getAppDataDirectory() {
        String override = System.getProperty("downloader.data.dir");
        if (override != null && !override.isBlank()) {
            return Paths.get(override);
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            return Paths.get(localAppData, APP_FOLDER_NAME);
        }
        return Paths.get(System.getProperty("user.home"), ".multithreaded-download-manager");
    }

    public static Path getLogsDirectory() {
        return getAppDataDirectory().resolve("logs");
    }

    public static Path getSettingsFile() {
        return getAppDataDirectory().resolve("settings.json");
    }

    public static Path getDownloadsStateFile() {
        return getAppDataDirectory().resolve("downloads.json");
    }

    public static Path getDownloadsDatabase() { return getAppDataDirectory().resolve("downloads.sqlite"); }

    public static Path getDefaultDownloadDirectory() {
        Path downloads = Paths.get(System.getProperty("user.home"), "Downloads");
        if (Files.exists(downloads) && Files.isDirectory(downloads)) {
            return downloads;
        }
        return Paths.get(System.getProperty("user.home"));
    }

    public static void ensureAppDirectoriesExist() throws IOException {
        Files.createDirectories(getAppDataDirectory());
        Files.createDirectories(getLogsDirectory());
    }
}
