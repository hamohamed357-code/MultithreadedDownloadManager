package com.downloader.persistence;

import com.downloader.model.Download;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.*;
import java.util.*;

/** Transactional transfer history with torrent blobs stored separately from metadata. */
public final class SqliteDownloadStateManager extends DownloadStateManager implements AutoCloseable {
    private final Path database;
    private final Path legacyFile;
    private final ObjectMapper readMapper = new ObjectMapper();
    private final ObjectMapper writeMapper = new ObjectMapper()
            .addMixIn(Download.class, DownloadWithoutTorrentBlobsMixin.class);
    private final Object lock = new Object();
    private Connection connection;

    private abstract static class DownloadWithoutTorrentBlobsMixin {
        @JsonIgnore abstract String getTorrentMetadata();
        @JsonIgnore abstract String getTorrentResumeData();
    }

    public SqliteDownloadStateManager(Path database, Path legacyFile) {
        super(legacyFile);
        this.database = database.toAbsolutePath();
        this.legacyFile = legacyFile;
    }

    private Connection open() throws SQLException, IOException {
        Files.createDirectories(database.getParent());
        if (connection != null && !connection.isClosed()) return connection;
        connection = DriverManager.getConnection("jdbc:sqlite:" + database);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=ON");
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA journal_mode=WAL");
            try (ResultSet version = statement.executeQuery("PRAGMA user_version")) {
                if (version.next() && version.getInt(1) > 1) throw new SQLException("Unsupported download database version");
            }
            statement.execute("CREATE TABLE IF NOT EXISTS transfers (id TEXT PRIMARY KEY, position INTEGER NOT NULL, document TEXT NOT NULL)");
            statement.execute("CREATE TABLE IF NOT EXISTS torrent_data (id TEXT PRIMARY KEY REFERENCES transfers(id) ON DELETE CASCADE, metadata BLOB, resume BLOB)");
            statement.execute("CREATE TABLE IF NOT EXISTS state_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
            statement.execute("PRAGMA user_version=1");
        } catch (SQLException ex) { connection.close(); connection = null; throw ex; }
        return connection;
    }

    @Override public List<Download> loadDownloads() {
        synchronized (lock) {
            try {
                Connection c = open();
                boolean migrated;
                try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT value FROM state_meta WHERE key='initialized'")) {
                    migrated = r.next();
                }
                if (!migrated) {
                    List<Download> old = super.loadDownloads();
                    if (Files.exists(legacyFile)) {
                        Path backup = legacyFile.resolveSibling(legacyFile.getFileName() + ".pre-sqlite.bak");
                        if (!Files.exists(backup)) Files.copy(legacyFile, backup, StandardCopyOption.COPY_ATTRIBUTES);
                    }
                    write(c, old);
                }
                List<Download> result = new ArrayList<>();
                try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(
                        "SELECT t.document, b.metadata, b.resume FROM transfers t LEFT JOIN torrent_data b ON t.id=b.id ORDER BY t.position")) {
                    while (r.next()) {
                        Download d = readMapper.readValue(r.getString(1), Download.class);
                        byte[] metadata = r.getBytes(2);
                        if (metadata != null) d.setTorrentMetadata(Base64.getEncoder().encodeToString(metadata));
                        byte[] resume = r.getBytes(3);
                        if (resume != null) d.setTorrentResumeData(Base64.getEncoder().encodeToString(resume));
                        if (!d.getSegments().isEmpty()) d.recalculateDownloadedSize();
                        result.add(d);
                    }
                }
                return result;
            } catch (Exception ex) {
                closeConnection();
                try { return super.loadDownloads(); }
                catch (RuntimeException fallback) {
                    fallback.addSuppressed(ex);
                    throw new IllegalStateException("Cannot load download database " + database, fallback);
                }
            }
        }
    }

    @Override public void saveDownloads(Collection<Download> downloads) {
        synchronized (lock) {
            try { write(open(), downloads); }
            catch (Exception ex) {
                closeConnection();
                try { super.saveDownloads(downloads); }
                catch (RuntimeException fallback) {
                    fallback.addSuppressed(ex);
                    throw new IllegalStateException("Cannot save download database " + database, fallback);
                }
            }
        }
    }

    @Override public void close() {
        synchronized (lock) {
            closeConnection();
        }
    }

    private void closeConnection() {
        if (connection == null) return;
        try { connection.close(); } catch (SQLException ignored) { }
        connection = null;
    }

    private void write(Connection c, Collection<Download> downloads) throws Exception {
        c.setAutoCommit(false);
        try (PreparedStatement transfer = c.prepareStatement("INSERT INTO transfers(id,position,document) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET position=excluded.position, document=excluded.document WHERE position<>excluded.position OR document<>excluded.document");
             PreparedStatement blob = c.prepareStatement("INSERT INTO torrent_data(id,metadata,resume) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET metadata=excluded.metadata,resume=excluded.resume WHERE metadata IS NOT excluded.metadata OR resume IS NOT excluded.resume");
             PreparedStatement removeBlob = c.prepareStatement("DELETE FROM torrent_data WHERE id=?");
             PreparedStatement remove = c.prepareStatement("DELETE FROM transfers WHERE id=?")) {
            Set<String> existing = new HashSet<>();
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT id FROM transfers")) {
                while (r.next()) existing.add(r.getString(1));
            }
            Set<String> existingBlobs = new HashSet<>();
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT id FROM torrent_data")) {
                while (r.next()) existingBlobs.add(r.getString(1));
            }
            int position = 0;
            if (downloads != null) for (Download download : downloads) {
                if (download == null) continue;
                Download d = download.snapshotForPersistence();
                transfer.setString(1, d.getId());
                transfer.setInt(2, position++);
                transfer.setString(3, writeMapper.writeValueAsString(d));
                transfer.executeUpdate();
                if (d.getTorrentMetadata() != null || d.getTorrentResumeData() != null) {
                    blob.setString(1, d.getId());
                    blob.setBytes(2, decode(d.getTorrentMetadata()));
                    blob.setBytes(3, decode(d.getTorrentResumeData()));
                    blob.executeUpdate();
                } else if (existingBlobs.contains(d.getId())) {
                    removeBlob.setString(1, d.getId());
                    removeBlob.executeUpdate();
                }
                existing.remove(d.getId());
            }
            for (String id : existing) { remove.setString(1, id); remove.executeUpdate(); }
            try (Statement s = c.createStatement()) { s.executeUpdate("INSERT OR REPLACE INTO state_meta(key,value) VALUES('initialized','1')"); }
            c.commit();
        } catch (Exception ex) { c.rollback(); throw ex; }
        finally { c.setAutoCommit(true); }
    }

    private static byte[] decode(String value) { return value == null ? null : Base64.getDecoder().decode(value); }
}
