package com.downloader.persistence;

import com.downloader.model.Download;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SqliteDownloadStateManagerTest {
    @TempDir Path dir;

    @Test void migratesOnceAndRoundTripsSeparateTorrentBlobs() {
        Path legacy = dir.resolve("downloads.json");
        Download d = new Download();
        d.setSourceType("TORRENT");
        d.setTorrentMetadata(Base64.getEncoder().encodeToString(new byte[]{1, 2, 3}));
        d.setTorrentResumeData(Base64.getEncoder().encodeToString(new byte[]{4, 5}));
        new DownloadStateManager(legacy).saveDownloads(List.of(d));
        try (var repo = new SqliteDownloadStateManager(dir.resolve("downloads.sqlite"), legacy)) {
            var migrated = repo.loadDownloads();
            assertEquals(1, migrated.size());
            assertEquals(d.getTorrentMetadata(), migrated.get(0).getTorrentMetadata());
            assertEquals(d.getTorrentResumeData(), migrated.get(0).getTorrentResumeData());
            assertTrue(Files.exists(dir.resolve("downloads.json.pre-sqlite.bak")));
            repo.saveDownloads(List.of());
            assertTrue(repo.loadDownloads().isEmpty());
        }
    }

    @Test void clearsStaleTorrentDataWhenBlobsBecomeNullAndOmitsBlobsFromJson() throws Exception {
        Path db = dir.resolve("downloads.sqlite");
        try (var repo = new SqliteDownloadStateManager(db, dir.resolve("downloads.json"))) {
            Download torrent = new Download();
            torrent.setSourceType("TORRENT");
            torrent.setTorrentMetadata(Base64.getEncoder().encodeToString(new byte[]{10, 20, 30}));
            torrent.setTorrentResumeData(Base64.getEncoder().encodeToString(new byte[]{40, 50}));
            repo.saveDownloads(List.of(torrent));

            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
                 Statement s = c.createStatement()) {
                try (ResultSet doc = s.executeQuery("SELECT document FROM transfers WHERE id='" + torrent.getId() + "'")) {
                    assertTrue(doc.next());
                    String json = doc.getString(1);
                    assertFalse(json.contains("torrentMetadata"));
                    assertFalse(json.contains("torrentResumeData"));
                }
                try (ResultSet count = s.executeQuery("SELECT COUNT(*) FROM torrent_data")) {
                    assertTrue(count.next());
                    assertEquals(1, count.getInt(1));
                }
            }

            torrent.setTorrentMetadata(null);
            torrent.setTorrentResumeData(null);
            repo.saveDownloads(List.of(torrent));

            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
                 Statement s = c.createStatement();
                 ResultSet count = s.executeQuery("SELECT COUNT(*) FROM torrent_data")) {
                assertTrue(count.next());
                assertEquals(0, count.getInt(1));
            }

            List<Download> loaded = repo.loadDownloads();
            assertEquals(1, loaded.size());
            assertNull(loaded.get(0).getTorrentMetadata());
            assertNull(loaded.get(0).getTorrentResumeData());
        }
    }
}
