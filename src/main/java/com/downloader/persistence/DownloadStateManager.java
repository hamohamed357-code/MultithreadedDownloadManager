package com.downloader.persistence;

import com.downloader.model.Download;
import com.downloader.util.AppLogger;
import com.downloader.util.AppPaths;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persists and restores download tasks and segment state as JSON using Jackson.
 * Uses atomic temp-file writes to prevent corruption on unexpected shutdowns.
 */
public class DownloadStateManager implements DownloadRepository {

    private static final Logger LOG = AppLogger.getLogger(DownloadStateManager.class);

    private final Path stateFile;
    private final ObjectMapper objectMapper;
    private final Object ioLock = new Object();

    public DownloadStateManager() {
        this(AppPaths.getDownloadsStateFile());
    }

    public DownloadStateManager(Path stateFile) {
        this.stateFile = stateFile;
        this.objectMapper = new ObjectMapper();
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    public Path getStateFile() {
        return stateFile;
    }

    public void saveDownloads(Collection<Download> downloads) {
        List<Download> snapshots = new ArrayList<>();
        if (downloads != null) {
            for (Download download : downloads) {
                if (download != null) {
                    snapshots.add(download.snapshotForPersistence());
                }
            }
        }

        synchronized (ioLock) {
            try {
                Path parent = stateFile.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Path tempFile = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
                objectMapper.writeValue(tempFile.toFile(), snapshots);

                if (Files.exists(stateFile)) {
                    Path backupFile = stateFile.resolveSibling(stateFile.getFileName() + ".bak");
                    try {
                        Files.copy(stateFile, backupFile, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException backupEx) {
                        LOG.log(Level.FINE, "Could not update state backup file", backupEx);
                    }
                }

                moveAtomically(tempFile, stateFile);
            } catch (IOException e) {
                LOG.log(Level.SEVERE, "Failed to save download state to " + stateFile, e);
            }
        }
    }

    public List<Download> loadDownloads() {
        synchronized (ioLock) {
            if (!Files.exists(stateFile)) {
                return new ArrayList<>();
            }
            try {
                if (Files.size(stateFile) == 0L) {
                    return new ArrayList<>();
                }
                List<Download> loaded = objectMapper.readValue(
                        stateFile.toFile(),
                        new TypeReference<List<Download>>() {
                        }
                );
                if (loaded == null) {
                    return new ArrayList<>();
                }
                for (Download d : loaded) {
                    if (d.getSegments() != null && !d.getSegments().isEmpty()) {
                        d.recalculateDownloadedSize();
                    }
                }
                return loaded;
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Corrupted or unreadable download state file: " + stateFile, e);
                backupCorruptedFile(stateFile);
                Path backupFile = stateFile.resolveSibling(stateFile.getFileName() + ".bak");
                if (Files.exists(backupFile)) {
                    try {
                        List<Download> recovered = objectMapper.readValue(
                                backupFile.toFile(),
                                new TypeReference<List<Download>>() {
                                }
                        );
                        if (recovered != null) {
                            LOG.info("Recovered download state from backup file: " + backupFile);
                            return recovered;
                        }
                    } catch (Exception backupEx) {
                        LOG.log(Level.WARNING, "Backup state file was also unreadable: " + backupFile, backupEx);
                    }
                }
                return new ArrayList<>();
            }
        }
    }

    private void backupCorruptedFile(Path file) {
        try {
            Path corruptedCopy = file.resolveSibling(file.getFileName() + ".corrupted." + System.currentTimeMillis());
            Files.move(file, corruptedCopy, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException moveEx) {
            LOG.log(Level.FINE, "Could not move corrupted state file", moveEx);
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
