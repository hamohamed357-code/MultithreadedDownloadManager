package com.downloader.ui;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.manager.DownloadManager;
import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;
import com.downloader.persistence.DownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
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
                assertEquals("Multithreaded Download Manager", frame.getTitle());
                settingsDialog.dispose();
                addDialog.dispose();
                frame.dispose();
            });
        } finally {
            manager.shutdown();
        }
    }
}
