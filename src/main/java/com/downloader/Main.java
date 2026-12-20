package com.downloader;

import com.downloader.manager.DownloadManager;
import com.downloader.ui.MainFrame;
import com.downloader.util.AppLogger;
import com.downloader.util.AppPaths;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Application entry point for the Multithreaded Download Manager.
 */
public final class Main {

    private static final Logger LOG = AppLogger.getLogger(Main.class);

    private Main() {
    }

    public static void main(String[] args) {
        try {
            AppPaths.ensureAppDirectoriesExist();
        } catch (IOException e) {
            System.err.println("Warning: Could not create application data directory: " + e.getMessage());
        }
        final java.util.concurrent.atomic.AtomicReference<MainFrame> frameRef = new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.List<Path> pending = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final SingleInstance instance;
        try {
            instance = SingleInstance.acquireOrForward(args, paths -> {
                MainFrame frame;
                synchronized (pending) {
                    frame = frameRef.get();
                    if (frame == null) {
                        pending.addAll(paths);
                        return;
                    }
                }
                SwingUtilities.invokeLater(() -> {
                    frame.showFromTray();
                    if (!paths.isEmpty()) frame.openFiles(paths);
                });
            });
            if (instance == null) return;
        } catch (IOException ex) {
            System.err.println("Could not activate the running VeloFetch instance: " + ex.getMessage());
            return;
        }
        AppLogger.init();
        LOG.info("Starting Multithreaded Download Manager...");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { instance.close(); } catch (IOException ignored) { }
        }, "single-instance-release"));

        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            LOG.log(Level.FINE, "Could not apply system Look & Feel", e);
        }

        DownloadManager downloadManager = new DownloadManager();
        downloadManager.initialize();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.info("JVM shutdown detected; saving download state...");
            downloadManager.shutdown();
        }, "app-shutdown-hook"));

        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame(downloadManager);
            List<Path> queuedPending;
            synchronized (pending) {
                frameRef.set(frame);
                queuedPending = pending.isEmpty() ? List.of() : List.copyOf(pending);
                pending.clear();
            }
            frame.setVisible(true);
            List<Path> openedFiles = Arrays.stream(args)
                    .map(String::trim)
                    .filter(value -> !value.isEmpty())
                    .map(Path::of)
                    .filter(path -> path.getFileName() != null
                            && path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".torrent"))
                    .toList();
            if (!openedFiles.isEmpty()) frame.openFiles(openedFiles);
            if (!queuedPending.isEmpty()) frame.openFiles(queuedPending);
        });
    }
}
