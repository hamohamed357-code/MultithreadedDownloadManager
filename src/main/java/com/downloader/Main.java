package com.downloader;

import com.downloader.manager.DownloadManager;
import com.downloader.ui.MainFrame;
import com.downloader.util.AppLogger;
import com.downloader.util.AppPaths;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.io.IOException;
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
        AppLogger.init();
        LOG.info("Starting Multithreaded Download Manager...");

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
            frame.setVisible(true);
        });
    }
}
