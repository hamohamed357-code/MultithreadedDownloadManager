package com.downloader.persistence;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.DownloadSettings;
import com.downloader.model.DownloadStatus;
import com.downloader.model.SegmentStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void savesAndRestoresDownloadStateCompletely() {
        Path stateFile = tempDir.resolve("downloads.json");
        DownloadStateManager manager = new DownloadStateManager(stateFile);

        Download d = new Download("https://example.com/archive.zip", "archive.zip", tempDir.toString(), 4);
        d.setTotalSize(1024L);
        d.setRangeSupported(true);
        d.setStatus(DownloadStatus.PAUSED);
        d.seteTag("\"abc123\"");
        d.setLastModified("Wed, 21 Oct 2026 07:28:00 GMT");

        DownloadSegment s0 = new DownloadSegment(0, 0, 511);
        s0.setDownloadedBytes(512);
        s0.setStatus(SegmentStatus.COMPLETED);

        DownloadSegment s1 = new DownloadSegment(1, 512, 1023);
        s1.setDownloadedBytes(128);
        s1.setStatus(SegmentStatus.PAUSED);
        s1.setRetryCount(2);

        d.setSegments(List.of(s0, s1));
        d.recalculateDownloadedSize();

        manager.saveDownloads(List.of(d));

        DownloadStateManager reloadedManager = new DownloadStateManager(stateFile);
        List<Download> loaded = reloadedManager.loadDownloads();

        assertEquals(1, loaded.size());
        Download restored = loaded.get(0);
        assertEquals(d.getId(), restored.getId());
        assertEquals("https://example.com/archive.zip", restored.getUrl());
        assertEquals("archive.zip", restored.getFileName());
        assertEquals(1024L, restored.getTotalSize());
        assertEquals(640L, restored.getDownloadedSize());
        assertEquals(DownloadStatus.PAUSED, restored.getStatus());
        assertEquals("\"abc123\"", restored.geteTag());
        assertEquals("Wed, 21 Oct 2026 07:28:00 GMT", restored.getLastModified());
        assertEquals(2, restored.getSegments().size());
        assertEquals(512L, restored.getSegments().get(0).getDownloadedBytes());
        assertEquals(SegmentStatus.COMPLETED, restored.getSegments().get(0).getStatus());
        assertEquals(128L, restored.getSegments().get(1).getDownloadedBytes());
        assertEquals(2, restored.getSegments().get(1).getRetryCount());
    }

    @Test
    void savesAndRestoresSettings() {
        Path settingsFile = tempDir.resolve("settings.json");
        SettingsManager manager = new SettingsManager(settingsFile);

        DownloadSettings settings = new DownloadSettings();
        settings.setDefaultDownloadDirectory(tempDir.toString());
        settings.setDefaultThreadCount(8);
        settings.setMaxSimultaneousDownloads(5);
        settings.setMaxRetries(4);
        settings.setKeepCompletedDownloadsInList(false);
        settings.setAutoResumeOnStartup(true);

        manager.saveSettings(settings);

        DownloadSettings loaded = new SettingsManager(settingsFile).loadSettings();
        assertEquals(tempDir.toString(), loaded.getDefaultDownloadDirectory());
        assertEquals(8, loaded.getDefaultThreadCount());
        assertEquals(5, loaded.getMaxSimultaneousDownloads());
        assertEquals(4, loaded.getMaxRetries());
        assertFalse(loaded.isKeepCompletedDownloadsInList());
        assertTrue(loaded.isAutoResumeOnStartup());
    }

    @Test
    void handlesCorruptedJsonStateFileGracefully() throws IOException {
        Path stateFile = tempDir.resolve("downloads.json");
        Files.writeString(stateFile, "{ this is not valid json !!!");

        DownloadStateManager manager = new DownloadStateManager(stateFile);
        List<Download> loaded = manager.loadDownloads();

        assertNotNull(loaded);
        assertTrue(loaded.isEmpty());
    }

    @Test
    void handlesCorruptedSettingsFileGracefully() throws IOException {
        Path settingsFile = tempDir.resolve("settings.json");
        Files.writeString(settingsFile, "corrupted-json-payload");

        SettingsManager manager = new SettingsManager(settingsFile);
        DownloadSettings loaded = manager.loadSettings();

        assertNotNull(loaded);
        assertEquals(DownloadSettings.DEFAULT_THREADS, loaded.getDefaultThreadCount());
    }
}
