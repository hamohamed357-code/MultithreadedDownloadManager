package com.downloader.persistence;

import com.downloader.model.DownloadSettings;
import com.downloader.util.AppLogger;
import com.downloader.util.AppPaths;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persists and loads application settings in JSON format.
 */
public class SettingsManager {

    private static final Logger LOG = AppLogger.getLogger(SettingsManager.class);

    private final Path settingsFile;
    private final ObjectMapper objectMapper;
    private final Object ioLock = new Object();

    public SettingsManager() {
        this(AppPaths.getSettingsFile());
    }

    public SettingsManager(Path settingsFile) {
        this.settingsFile = settingsFile;
        this.objectMapper = new ObjectMapper();
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    public Path getSettingsFile() {
        return settingsFile;
    }

    public DownloadSettings loadSettings() {
        synchronized (ioLock) {
            if (!Files.exists(settingsFile)) {
                DownloadSettings defaults = new DownloadSettings();
                saveSettings(defaults);
                return defaults;
            }
            try {
                if (Files.size(settingsFile) == 0L) {
                    return new DownloadSettings();
                }
                DownloadSettings loaded = objectMapper.readValue(settingsFile.toFile(), DownloadSettings.class);
                return loaded != null ? loaded : new DownloadSettings();
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Failed to read settings file (falling back to defaults): " + settingsFile, e);
                return new DownloadSettings();
            }
        }
    }

    public void saveSettings(DownloadSettings settings) {
        if (settings == null) {
            return;
        }
        synchronized (ioLock) {
            try {
                Path parent = settingsFile.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Path tempFile = settingsFile.resolveSibling(settingsFile.getFileName() + ".tmp");
                objectMapper.writeValue(tempFile.toFile(), settings);
                try {
                    Files.move(tempFile, settingsFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tempFile, settingsFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                LOG.log(Level.SEVERE, "Failed to save settings to " + settingsFile, e);
            }
        }
    }
}
