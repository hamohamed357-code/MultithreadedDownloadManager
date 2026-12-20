package com.downloader.engine.torrent;

import com.frostwire.jlibtorrent.AddTorrentParams;
import com.frostwire.jlibtorrent.AlertListener;
import com.frostwire.jlibtorrent.SessionManager;
import com.frostwire.jlibtorrent.SessionParams;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.jlibtorrent.TorrentHandle;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.AlertType;
import com.frostwire.jlibtorrent.alerts.MetadataReceivedAlert;
import com.frostwire.jlibtorrent.swig.error_code;
import com.frostwire.jlibtorrent.swig.libtorrent;
import com.frostwire.jlibtorrent.swig.settings_pack;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Owns the native session shared by all torrent transfers. */
public final class TorrentSession implements AutoCloseable {
    private static final String DHT_BOOTSTRAP_NODES =
            "dht.libtorrent.org:25401,router.bittorrent.com:6881,dht.transmissionbt.com:6881,"
                    + "router.utorrent.com:6881,dht.aelitis.com:6881";
    private static final List<String> FALLBACK_TRACKERS = List.of(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://tracker.moeking.me:6969/announce");

    private SessionManager session;
    private boolean closed;
    private final SessionParams params;
    private int uploadKiBps;

    private final java.util.Map<String, java.util.concurrent.CompletableFuture<Void>> activeLookups =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> cancelledLookups =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    public TorrentSession() { this(null); }
    public TorrentSession(SessionParams params) { this.params = params; }

    public synchronized SessionManager get() throws IOException {
        if (closed) throw new IllegalStateException("Torrent session is closed.");
        if (session == null) {
            TorrentRuntime.prepare();
            SessionManager created = new SessionManager();
            try {
                SessionParams effective = params != null ? params : defaultSessionParams();
                created.start(effective);
            } catch (RuntimeException | LinkageError ex) {
                created.stop();
                throw ex;
            }
            created.uploadRateLimit(uploadKiBps * 1024);
            session = created;
        }
        return session;
    }

    private static SessionParams defaultSessionParams() {
        SettingsPack pack = new SettingsPack();
        pack.enableDht(true);
        pack.broadcastLSD(true);
        pack.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true);
        pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true);
        pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true);
        pack.listenInterfaces("0.0.0.0:0,[::]:0");
        pack.setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), DHT_BOOTSTRAP_NODES);
        return new SessionParams(pack);
    }

    /**
     * Fetches torrent metadata bytes for a magnet URI without writing payload files to disk.
     * Supports early cancellation and reuses any already-loaded handle for the same info-hash.
     */
    public byte[] fetchMagnet(String magnetUri, int timeoutSeconds, BooleanSupplier cancelled) throws IOException {
        if (!TorrentSources.isMagnet(magnetUri)) {
            throw new IllegalArgumentException("A valid magnet link is required.");
        }
        SessionManager sm = get();
        AddTorrentParams addParams = AddTorrentParams.parseMagnetUri(magnetUri.trim());
        java.util.ArrayList<String> trackers = addParams.trackers();
        for (String tracker : FALLBACK_TRACKERS) if (!trackers.contains(tracker)) trackers.add(tracker);
        addParams.trackers(trackers);
        Sha1Hash infoHash = addParams.infoHash();
        TorrentHandle existing = sm.find(infoHash);
        if (existing != null && existing.isValid() && existing.status().hasMetadata()) {
            TorrentInfo info = existing.torrentFile();
            if (info != null && info.isValid()) return info.bencode();
        }
        addParams.swig().set_disabled_storage();
        addParams.flags(addParams.flags()
                .or_(libtorrent.getUpload_mode())
                .and_(libtorrent.getAuto_managed().inv())
                .and_(libtorrent.getPaused().inv()));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<byte[]> metadataRef = new AtomicReference<>();
        String targetHash = infoHash.toString();
        AlertListener listener = new AlertListener() {
            @Override public int[] types() {
                return new int[]{AlertType.METADATA_RECEIVED.swig()};
            }

            @Override public void alert(Alert<?> alert) {
                if (!(alert instanceof MetadataReceivedAlert mra)) return;
                try {
                    TorrentHandle h = mra.handle();
                    if (h == null || !h.isValid() || !targetHash.equals(h.infoHash().toString())) return;
                    byte[] bytes = mra.torrentData(true);
                    if (bytes != null && bytes.length > 0 && bytes.length <= TorrentSources.MAX_METADATA_BYTES) {
                        metadataRef.compareAndSet(null, bytes);
                        latch.countDown();
                    }
                } catch (RuntimeException | LinkageError ignored) { }
            }
        };

        TorrentHandle temporaryHandle = null;
        boolean addedByUs = false;
        java.util.concurrent.CompletableFuture<Void> lookupDone = new java.util.concurrent.CompletableFuture<>();
        cancelledLookups.remove(targetHash);
        activeLookups.put(targetHash, lookupDone);
        sm.addListener(listener);
        try {
            if (existing == null || !existing.isValid()) {
                error_code error = new error_code();
                var nativeHandle = sm.swig().add_torrent(addParams.swig(), error);
                if (error.value() != 0 || !nativeHandle.is_valid()) {
                    throw new IOException("Could not start magnet metadata lookup: " + error.message());
                }
                temporaryHandle = new TorrentHandle(nativeHandle);
                addedByUs = true;
            } else {
                temporaryHandle = existing;
            }

            long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(1, timeoutSeconds));
            while (System.nanoTime() < deadlineNanos) {
                if ((cancelled != null && cancelled.getAsBoolean()) || cancelledLookups.contains(targetHash)) {
                    throw new IOException("Magnet lookup cancelled.");
                }
                byte[] received = metadataRef.get();
                if (received != null) return received;
                if (temporaryHandle.isValid() && temporaryHandle.status().hasMetadata()) {
                    TorrentInfo info = temporaryHandle.torrentFile();
                    if (info != null && info.isValid()) return info.bencode();
                }
                try {
                    if (latch.await(150, TimeUnit.MILLISECONDS)) {
                        received = metadataRef.get();
                        if (received != null) return received;
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Magnet lookup interrupted.", ex);
                }
            }
            throw new IOException("Timed out waiting for magnet metadata (no peers or DHT response yet).");
        } finally {
            sm.removeListener(listener);
            if (addedByUs && temporaryHandle != null && temporaryHandle.isValid()) {
                try { sm.remove(temporaryHandle); } catch (RuntimeException | LinkageError ignored) { }
            }
            activeLookups.remove(targetHash, lookupDone);
            cancelledLookups.remove(targetHash);
            lookupDone.complete(null);
        }
    }

    /** Cancels any temporary metadata lookup for the given info-hash and waits for handle removal. */
    public void awaitLookupCleanup(Sha1Hash infoHash) {
        if (infoHash == null) return;
        String key = infoHash.toString();
        cancelledLookups.add(key);
        var pending = activeLookups.get(key);
        if (pending != null) {
            try { pending.get(3, TimeUnit.SECONDS); } catch (Exception ignored) { }
        }
    }

    public synchronized void setUploadKiBps(int value) {
        uploadKiBps = Math.max(0, Math.min(1048576, value));
        if (session != null) session.uploadRateLimit(uploadKiBps * 1024);
    }

    @Override public synchronized void close() {
        closed = true;
        if (session != null) { session.stop(); session = null; }
    }
}
