package com.downloader.organization;

import com.downloader.engine.HttpDownloadClient;
import com.downloader.manager.DownloadManager;
import com.downloader.persistence.SqliteDownloadStateManager;
import com.downloader.persistence.SettingsManager;
import com.downloader.progress.ProgressTracker;
import com.downloader.verification.FileVerifier;
import com.downloader.ui.DownloadTableModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BatchOrganizationTest {
    @TempDir Path dir;

    @Test void queuesOnceWithMetadataAndPersistsPackages() {
        var store = new SqliteDownloadStateManager(dir.resolve("downloads.sqlite"), dir.resolve("legacy.json"));
        var manager = new DownloadManager(new HttpDownloadClient(), store, new SettingsManager(dir.resolve("settings.json")),
                new ProgressTracker(), new FileVerifier()) {
            @Override public void dispatchQueuedDownloads() { }
        };
        try {
            manager.initialize();
            var result = manager.addCollectedDownloads(List.of(
                    new CollectedDownload("https://example.org/a.pdf", "same.pdf", dir.toString(), 4, "Documents", "p1", "Work", false),
                    new CollectedDownload("https://EXAMPLE.org:443/a.pdf#fragment", "same.pdf", dir.toString(), 4, "Documents", "p1", "Work", false),
                    new CollectedDownload("https://example.org/b.pdf", "same.pdf", dir.toString(), 4, "Documents", "p2", "work", false),
                    new CollectedDownload("invalid", "bad", dir.toString(), 4, "", "", "", false)));
            assertEquals(2, result.added());
            assertEquals(2, result.skipped().size());
            var downloads = manager.getDownloadsSnapshot();
            assertEquals(downloads.get(0).getPackageId(), downloads.get(1).getPackageId());
            assertNotEquals(downloads.get(0).getTargetFilePath(), downloads.get(1).getTargetFilePath());
            var restored = store.loadDownloads();
            assertEquals("Work", restored.get(0).getPackageName());
            assertEquals("Documents", restored.get(0).getCategory());
            var table = new DownloadTableModel();
            table.setDownloads(downloads); table.setGrouped(true);
            assertEquals(3, table.getRowCount());
            assertTrue(table.isGroupRow(0));
            table.toggleGroup(0);
            assertEquals(1, table.getRowCount());
            table.toggleGroup(0);
            assertNotNull(table.getDownloadAt(1));
            manager.organizeDownloads(List.of(downloads.get(0).getId()), "Research", "");
            assertEquals("Research", downloads.get(0).getCategory());
            assertEquals("", downloads.get(0).getPackageId());
        } finally { manager.shutdown(); }
    }

    @Test void settingsRoundTripRulesAndPresets() {
        var settings = new SettingsManager(dir.resolve("settings.json"));
        var value = settings.loadSettings();
        value.setCategoryRules(List.of(new CategoryRule("Work", "pdf", "example.org", dir.toString())));
        value.setDownloadPresets(List.of(new DownloadPreset("Books", dir.toString(), 8, "Documents", "Reading", "{name}.{ext}")));
        settings.saveSettings(value.copy());
        var restored = settings.loadSettings();
        assertEquals("Work", restored.getCategoryRules().get(0).category());
        assertEquals(8, restored.getDownloadPresets().get(0).threads());
    }

    @Test void handlesThousandLinksWithCollidingNames() {
        var store = new SqliteDownloadStateManager(dir.resolve("large.sqlite"), dir.resolve("legacy.json"));
        var manager = new DownloadManager(new HttpDownloadClient(), store, new SettingsManager(dir.resolve("settings.json")),
                new ProgressTracker(), new FileVerifier()) {
            @Override public void dispatchQueuedDownloads() { }
        };
        try {
            manager.initialize();
            var batch = new java.util.ArrayList<CollectedDownload>();
            for (int i = 0; i < 1000; i++) batch.add(new CollectedDownload(
                    "https://example.org/" + i, "same.bin", dir.toString(), 4, "Other", "", "", false));
            assertEquals(1000, manager.addCollectedDownloads(batch).added());
            assertEquals(1000, manager.getDownloadsSnapshot().stream()
                    .map(d -> d.getTargetFilePath()).distinct().count());
            assertEquals(1000, store.loadDownloads().size());
        } finally { manager.shutdown(); }
    }
}
