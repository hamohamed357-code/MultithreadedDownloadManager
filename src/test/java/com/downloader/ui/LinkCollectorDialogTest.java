package com.downloader.ui;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.manager.DownloadManager;
import com.downloader.persistence.SqliteDownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class LinkCollectorDialogTest {
    @TempDir Path dir;

    @Test void reviewsAndQueuesWithoutStartingTransfers() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var manager = new DownloadManager(new HttpDownloadClient(),
                new SqliteDownloadStateManager(dir.resolve("state.sqlite"), dir.resolve("legacy.json")),
                new SettingsManager(dir.resolve("settings.json")), new ProgressTracker(), new FileVerifier()) {
            @Override public void dispatchQueuedDownloads() { }
        };
        manager.initialize();
        var settings = manager.getSettings();
        settings.setDefaultDownloadDirectory(Path.of("target", "collector-test-downloads").toString());
        manager.updateSettings(settings);
        var dialog = new AtomicReference<LinkCollectorDialog>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                var d = new LinkCollectorDialog(null, manager, "https://example.org/a.pdf\nhttps://example.org/b.mp4");
                dialog.set(d);
                button(d, "Review links").doClick();
            });
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (System.nanoTime() < deadline) {
                var ready = new java.util.concurrent.atomic.AtomicBoolean();
                SwingUtilities.invokeAndWait(() -> ready.set(button(dialog.get(), "Queue selected").isEnabled()));
                if (ready.get()) break;
                Thread.sleep(50);
            }
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(button(dialog.get(), "Queue selected").isEnabled());
                if (Boolean.getBoolean("collector.preview")) preview(dialog.get());
                button(dialog.get(), "Queue selected").doClick();
            });
            while (manager.getDownloadsSnapshot().size() < 2 && System.nanoTime() < deadline) Thread.sleep(50);
            assertEquals(2, manager.getDownloadsSnapshot().size());
            assertEquals("Documents", manager.getDownloadsSnapshot().get(0).getCategory());
            assertEquals("Video", manager.getDownloadsSnapshot().get(1).getCategory());
        } finally {
            if (dialog.get() != null) SwingUtilities.invokeAndWait(() -> dialog.get().dispose());
            manager.shutdown();
        }
    }

    private static AbstractButton button(Component component, String text) {
        if (component instanceof AbstractButton b && text.equals(b.getText())) return b;
        if (component instanceof Container c) for (Component child : c.getComponents()) {
            AbstractButton found = button(child, text); if (found != null) return found;
        }
        return null;
    }

    private static void layout(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) layout(child);
        }
    }

    private static void preview(LinkCollectorDialog dialog) {
        try {
            var content = dialog.getContentPane();
            content.setSize(dialog.getSize()); layout(content);
            var image = new java.awt.image.BufferedImage(content.getWidth(), content.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics(); content.printAll(g); g.dispose();
            java.nio.file.Files.createDirectories(Path.of("target"));
            javax.imageio.ImageIO.write(image, "png", Path.of("target", "collector-preview.png").toFile());
        } catch (Exception ex) { throw new RuntimeException(ex); }
    }
}
