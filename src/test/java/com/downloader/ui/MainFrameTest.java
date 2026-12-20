package com.downloader.ui;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import com.downloader.model.TorrentFileProgress;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.TableColumn;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MainFrameTest {

    @TempDir
    Path tempDir;

    @Test
    void tableModelFormatsDownloadColumnsAccurately() {
        DownloadTableModel model = new DownloadTableModel();
        Download d = new Download("http://example.com/test.zip", "test.zip", tempDir.toString(), 4);
        d.setTotalSize(1000L);
        d.setDownloadedSize(250L);
        d.setRangeSupported(true);
        d.setStatus(DownloadStatus.DOWNLOADING);
        d.setActiveThreadCount(4);
        d.setCurrentSpeedBytesPerSec(2048.0);
        d.setEstimatedRemainingSeconds(15L);

        model.setDownloads(List.of(d));

        assertEquals(1, model.getRowCount());
        assertEquals("test.zip", model.getValueAt(0, DownloadTableModel.COL_FILE_NAME));
        assertEquals("25.0%", model.getValueAt(0, DownloadTableModel.COL_PERCENTAGE));
        assertSame(d, model.getValueAt(0, DownloadTableModel.COL_PROGRESS_BAR));
        assertEquals(25.0, d.getProgressPercentage(), 0.01);
        assertEquals("2.00 KB/s", model.getValueAt(0, DownloadTableModel.COL_SPEED));
        assertEquals("15s", model.getValueAt(0, DownloadTableModel.COL_ETA));
        assertEquals("4 / 4", model.getValueAt(0, DownloadTableModel.COL_THREADS));
        assertEquals(DownloadStatus.DOWNLOADING, model.getValueAt(0, DownloadTableModel.COL_STATUS));
    }

    @Test
    void configureColumnSetsPreferredWidthAndCustomRenderers() {
        TableColumn progress = new TableColumn(DownloadTableModel.COL_PROGRESS_BAR);
        MainFrame.configureColumn(progress);
        assertEquals(180, progress.getPreferredWidth());
        assertNotNull(progress.getCellRenderer());
        assertEquals("SmoothProgressRenderer", progress.getCellRenderer().getClass().getSimpleName());

        TableColumn status = new TableColumn(DownloadTableModel.COL_STATUS);
        MainFrame.configureColumn(status);
        assertEquals(115, status.getPreferredWidth());
        assertNotNull(status.getCellRenderer());
        assertEquals("PillStatusRenderer", status.getCellRenderer().getClass().getSimpleName());

        TableColumn threads = new TableColumn(DownloadTableModel.COL_THREADS);
        MainFrame.configureColumn(threads);
        assertEquals(70, threads.getPreferredWidth());
        assertNotNull(threads.getCellRenderer());
        assertEquals("TextCellRenderer", threads.getCellRenderer().getClass().getSimpleName());
    }

    @Test
    void constructsAndDisposesGuiComponentsWithoutErrors() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Skipping GUI frame construction in headless environment");

        Path appDir = tempDir.resolve("ui-smoke");
        DownloadManager manager = new DownloadManager(
                new HttpDownloadClient(),
                new DownloadStateManager(appDir.resolve("downloads.json")),
                new SettingsManager(appDir.resolve("settings.json")),
                new ProgressTracker(),
                new FileVerifier()
        );
        manager.initialize();

        try {
            SwingUtilities.invokeAndWait(() -> {
                MainFrame frame = new MainFrame(manager);
                AddDownloadDialog addDialog = new AddDownloadDialog(frame, manager);
                SettingsDialog settingsDialog = new SettingsDialog(frame, manager);
                assertNotNull(frame.getTitle());
                assertEquals("VeloFetch", frame.getTitle());
                assertNotNull(findButton(frame, "Overview"));
                if (Boolean.getBoolean("ui.preview")) writePreview(frame, "workspace-light-preview.png");
                findButton(frame, "Torrents").doClick();
                assertTrue(findButton(frame, "Torrents").isSelected());
                findButton(frame, "Downloads").doClick();
                assertTrue(findButton(frame, "Downloads").isSelected());
                findButton(frame, "Packages").doClick();
                assertTrue(findButton(frame, "Packages").isSelected());
                findButton(frame, "History").doClick();
                assertTrue(findButton(frame, "History").isSelected());
                assertNotNull(findButton(frame, "Export CSV"));
                assertNotNull(findButton(frame, "Collect links"));
                findButton(frame, "Switch to dark").doClick();
                assertTrue(manager.getSettings().isDarkTheme());
                findButton(frame, "Overview").doClick();
                assertTrue(findButton(frame, "Overview").isSelected());
                if (Boolean.getBoolean("ui.preview")) {
                    writePreview(frame, "workspace-dark-preview.png");
                }
                findButton(frame, "Switch to light").doClick();
                assertFalse(manager.getSettings().isDarkTheme());

                // Verify More menu items sync without leaking listeners across rebuilds
                assertEquals(1, frame.maxMoreButtonEnabledListenerCount());
                JPopupMenu moreMenu = frame.getMoreMenu();
                assertEquals(1, countButtons(moreMenu, "Choose torrent files"));
                assertFalse(findButton(moreMenu, "Cancel").isEnabled());
                assertFalse(findButton(moreMenu, "Remove").isEnabled());
                assertFalse(findButton(moreMenu, "Copy URL").isEnabled());
                assertFalse(findButton(moreMenu, "Copy SHA-256").isEnabled());
                assertFalse(findButton(moreMenu, "Play Torrent").isEnabled());
                assertFalse(findButton(moreMenu, "Torrent details").isEnabled());
                assertFalse(findButton(moreMenu, "Recheck torrent files").isEnabled());
                assertFalse(findButton(moreMenu, "Choose torrent files").isEnabled());
                assertFalse(findButton(moreMenu, "Clear Completed").isEnabled());

                // Verify column toggle restores preferred width and custom renderer
                JTable table = frame.getDownloadTable();
                frame.setColumnVisible(DownloadTableModel.COL_THREADS, true);
                TableColumn restoredThreads = table.getColumnModel().getColumn(table.getColumnCount() - 1);
                assertEquals(70, restoredThreads.getPreferredWidth());
                assertEquals("TextCellRenderer", restoredThreads.getCellRenderer().getClass().getSimpleName());
                frame.setColumnVisible(DownloadTableModel.COL_PROGRESS_BAR, false);
                frame.setColumnVisible(DownloadTableModel.COL_PROGRESS_BAR, true);
                TableColumn restoredProgress = table.getColumnModel().getColumn(table.getColumnCount() - 1);
                assertEquals(180, restoredProgress.getPreferredWidth());
                assertEquals("SmoothProgressRenderer", restoredProgress.getCellRenderer().getClass().getSimpleName());

                // Verify dynamic More item enabling for HTTP vs Torrent selection
                Download http = new Download("http://example.com/file.zip", "file.zip", tempDir.toString(), 2);
                http.setStatus(DownloadStatus.DOWNLOADING);
                http.setSha256Checksum("abc123");
                Download torrent = new Download("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567", "ubuntu.iso", tempDir.toString(), 2);
                torrent.setSourceType("TORRENT");
                torrent.setStatus(DownloadStatus.AWAITING_SELECTION);
                torrent.setTorrentFiles(List.of(new TorrentFileProgress(0, "ubuntu.iso", 1024L, 0L, true)));
                DownloadTableModel model = (DownloadTableModel) table.getModel();
                model.setDownloads(List.of(http, torrent));

                table.setRowSelectionInterval(0, 0);
                assertTrue(findButton(moreMenu, "Cancel").isEnabled());
                assertTrue(findButton(moreMenu, "Remove").isEnabled());
                assertTrue(findButton(moreMenu, "Copy URL").isEnabled());
                assertTrue(findButton(moreMenu, "Copy SHA-256").isEnabled());
                assertFalse(findButton(moreMenu, "Play Torrent").isEnabled());
                assertFalse(findButton(moreMenu, "Torrent details").isEnabled());
                assertFalse(findButton(moreMenu, "Recheck torrent files").isEnabled());
                assertFalse(findButton(moreMenu, "Choose torrent files").isEnabled());

                table.setRowSelectionInterval(1, 1);
                assertTrue(findButton(moreMenu, "Play Torrent").isEnabled());
                assertTrue(findButton(moreMenu, "Torrent details").isEnabled());
                assertTrue(findButton(moreMenu, "Recheck torrent files").isEnabled());
                assertTrue(findButton(moreMenu, "Choose torrent files").isEnabled());

                settingsDialog.dispose();
                addDialog.dispose();
                frame.dispose();
            });
        } finally {
            manager.shutdown();
        }
    }

    @Test
    void clearCompletedMoreMenuItemSyncsWithCompletedDownloads() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Skipping GUI frame construction in headless environment");

        Path appDir = tempDir.resolve("ui-clear-completed");
        Download completed = new Download("http://example.com/done.zip", "done.zip", tempDir.toString(), 1);
        completed.setStatus(DownloadStatus.COMPLETED);
        DownloadStateManager state = new DownloadStateManager(appDir.resolve("downloads.json"));
        state.saveDownloads(List.of(completed));
        DownloadManager manager = new DownloadManager(
                new HttpDownloadClient(),
                state,
                new SettingsManager(appDir.resolve("settings.json")),
                new ProgressTracker(),
                new FileVerifier()
        );
        manager.initialize();

        try {
            final MainFrame[] holder = new MainFrame[1];
            SwingUtilities.invokeAndWait(() -> {
                MainFrame frame = new MainFrame(manager);
                holder[0] = frame;
                assertTrue(findButton(frame.getMoreMenu(), "Clear Completed").isEnabled());
            });
            manager.clearCompleted();
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(findButton(holder[0].getMoreMenu(), "Clear Completed").isEnabled());
                holder[0].dispose();
            });
        } finally {
            manager.shutdown();
        }
    }

    private static int countButtons(Component component, String text) {
        int count = (component instanceof AbstractButton button && text.equals(button.getText())) ? 1 : 0;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                count += countButtons(child, text);
            }
        }
        return count;
    }

    private static AbstractButton findButton(Component component, String text) {
        if (component instanceof AbstractButton button && text.equals(button.getText())) return button;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                AbstractButton result = findButton(child, text);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void layoutTree(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) layoutTree(child);
        }
    }

    private static void writePreview(MainFrame frame, String filename) {
        try {
            var content = frame.getContentPane();
            content.setSize(frame.getSize());
            layoutTree(content);
            var image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            content.printAll(graphics);
            graphics.dispose();
            Files.createDirectories(Path.of("target"));
            ImageIO.write(image, "png", Path.of("target", filename).toFile());
        } catch (Exception ex) { throw new RuntimeException(ex); }
    }
}
