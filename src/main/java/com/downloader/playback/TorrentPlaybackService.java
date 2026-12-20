package com.downloader.playback;

import com.frostwire.jlibtorrent.*;
import com.frostwire.jlibtorrent.alerts.Alert;
import com.frostwire.jlibtorrent.alerts.ReadPieceAlert;
import com.sun.jna.Pointer;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Local, seekable playback of verified torrent pieces. URLs exist only for this app session. */
public final class TorrentPlaybackService implements AutoCloseable {
    public record MediaFile(int index, String path, long size, long offset, int pieceLength) {
        @Override public String toString() { return path; }
    }
    public record ByteRange(long start, long end) { }
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "torrent-playback"); t.setDaemon(true); return t;
    });
    private HttpServer server;

    public void attach(String id, TorrentHandle handle, SessionManager session, Path root, List<Integer> selection) {
        Entry entry = new Entry(handle, session, root.toAbsolutePath().normalize(), selection);
        Entry old = entries.put(id, entry);
        if (old != null) old.detach(false);
        session.addListener(entry.alerts);
    }

    public List<MediaFile> files(String id) {
        Entry entry = entries.get(id);
        if (entry == null) return List.of();
        return entry.files();
    }

    public synchronized URI open(String id, int index) throws IOException {
        Entry entry = entries.get(id);
        if (entry == null) throw new IOException("Torrent is not available for playback.");
        MediaFile file = entry.files().stream().filter(f -> f.index() == index).findFirst()
                .orElseThrow(() -> new IOException("File is not available for playback."));
        if (server == null) {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", this::serve);
            server.setExecutor(workers); server.start();
        }
        String token = UUID.randomUUID().toString();
        tickets.put(token, new Ticket(entry, file));
        return URI.create("http://" + (server.getAddress().getAddress() instanceof Inet6Address ? "[::1]" : "127.0.0.1")
                + ":" + server.getAddress().getPort() + "/" + token);
    }

    /** Opens the browser player page while retaining the direct media URL for other players. */
    public URI openPlayer(String id, int index) throws IOException {
        return URI.create(open(id, index).toString() + "/player");
    }

    public void detach(String id, boolean completed) {
        Entry entry = entries.get(id);
        if (entry == null) return;
        entry.detach(completed);
        if (!completed) forget(id);
    }
    public void forget(String id) {
        Entry entry = entries.remove(id);
        if (entry != null) { entry.detach(false); tickets.entrySet().removeIf(t -> t.getValue().entry == entry); }
    }

    private record Ticket(Entry entry, MediaFile file) { }
    private static final class Entry {
        volatile TorrentHandle handle;
        final SessionManager session;
        final Path root;
        final Set<Integer> selected;
        final Map<Integer, PieceRequest> pending = new ConcurrentHashMap<>();
        volatile List<MediaFile> cached = List.of();
        volatile boolean completed;
        volatile boolean detached;
        final AlertListener alerts;

        Entry(TorrentHandle handle, SessionManager session, Path root, List<Integer> selection) {
            this.handle = handle; this.session = session; this.root = root; selected = Set.copyOf(selection);
            String hash = handle.infoHash().toString();
            alerts = new AlertListener() {
                public int[] types() { return null; }
                public void alert(Alert<?> alert) {
                    if (!(alert instanceof ReadPieceAlert piece)) return;
                    try {
                        if (!hash.equals(piece.handle().infoHash().toString())) return;
                        PieceRequest request = pending.get(piece.piece());
                        if (request == null) return;
                        if (piece.bufferPtr() == 0 || piece.size() <= 0) request.future.completeExceptionally(new IOException("Piece read failed"));
                        else request.future.complete(new Pointer(piece.bufferPtr()).getByteArray(0, piece.size()));
                    } catch (RuntimeException ex) {
                        pending.values().forEach(r -> r.future.completeExceptionally(ex));
                    }
                }
            };
        }

        synchronized List<MediaFile> files() {
            if (detached || handle == null) return cached;
            try {
                TorrentInfo info = handle.torrentFile();
                if (info == null || !info.isValid()) return List.of();
                FileStorage storage = info.files();
                List<MediaFile> result = new ArrayList<>();
                for (int i = 0; i < info.numFiles(); i++) {
                    String path = storage.filePath(i);
                    if (!storage.padFileAt(i) && (selected.isEmpty() || selected.contains(i)) && mediaType(path)
                            && root.resolve(path).normalize().startsWith(root))
                        result.add(new MediaFile(i, path, storage.fileSize(i), storage.fileOffset(i), info.pieceLength()));
                }
                cached = List.copyOf(result); return cached;
            } catch (RuntimeException ex) { return cached; }
        }
        synchronized void detach(boolean done) {
            if (detached) return;
            if (done) files();
            synchronized (pending) {
                completed = done; detached = true;
                handle = null;
                pending.values().forEach(r -> r.future.completeExceptionally(new IOException("Torrent stopped")));
            }
            session.removeListener(alerts);
        }
        byte[] piece(int index) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            TorrentHandle h;
            PieceRequest request;
            synchronized (pending) {
                h = handle;
                if (h == null || detached) throw new IOException("Torrent stopped");
                request = pending.get(index);
                if (request == null) {
                    request = new PieceRequest();
                    pending.put(index, request);
                    h.setPieceDeadline(index, 0);
                }
                request.users++;
            }
            try {
                while (!h.havePiece(index) && !request.future.isDone()) {
                    if (detached || System.nanoTime() > deadline) throw new IOException("Waiting for torrent piece timed out");
                    Thread.sleep(100);
                }
                synchronized (pending) {
                    if (detached) throw new IOException("Torrent stopped");
                    if (!request.readStarted && !request.future.isDone()) {
                        request.readStarted = true;
                        h.readPiece(index);
                    }
                }
                long remaining = Math.max(1, deadline - System.nanoTime());
                return request.future.get(remaining, TimeUnit.NANOSECONDS);
            } finally {
                synchronized (pending) {
                    if (--request.users == 0) {
                        pending.remove(index, request);
                        if (!detached) h.resetPieceDeadline(index);
                    }
                }
            }
        }
    }
    private static final class PieceRequest {
        final CompletableFuture<byte[]> future = new CompletableFuture<>();
        int users;
        boolean readStarted;
    }

    private void serve(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            boolean player = path.endsWith("/player");
            String token = player ? path.substring(1, path.length() - "/player".length()) : path.substring(1);
            Ticket ticket = tickets.get(token);
            String method = exchange.getRequestMethod();
            if (ticket == null || !(method.equals("GET") || method.equals("HEAD"))) {
                exchange.sendResponseHeaders(404, -1); return;
            }
            if (player) {
                byte[] html = PLAYER_PAGE.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                exchange.getResponseHeaders().set("Cache-Control", "no-store");
                exchange.sendResponseHeaders(200, method.equals("HEAD") ? -1 : html.length);
                if (method.equals("GET")) exchange.getResponseBody().write(html);
                return;
            }
            MediaFile file = ticket.file;
            String header = exchange.getRequestHeaders().getFirst("Range");
            ByteRange range;
            try { range = parseRange(header, file.size()); }
            catch (IllegalArgumentException ex) {
                exchange.getResponseHeaders().set("Content-Range", "bytes */" + file.size());
                exchange.sendResponseHeaders(416, -1); return;
            }
            long length = range.end - range.start + 1;
            byte[] firstPiece = null;
            int firstIndex = -1;
            if (length > 0 && method.equals("GET") && !ticket.entry.completed) {
                firstIndex = Math.toIntExact((file.offset + range.start) / file.pieceLength);
                try { firstPiece = ticket.entry.piece(firstIndex); }
                catch (Exception ex) {
                    if (!ticket.entry.completed) {
                        exchange.getResponseHeaders().set("Retry-After", "2");
                        exchange.sendResponseHeaders(503, -1); return;
                    }
                }
            }
            exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
            String type = URLConnection.guessContentTypeFromName(file.path());
            exchange.getResponseHeaders().set("Content-Type", type == null ? "application/octet-stream" : type);
            exchange.getResponseHeaders().set("Content-Length", Long.toString(length));
            if (header != null) exchange.getResponseHeaders().set("Content-Range", "bytes " + range.start + "-" + range.end + "/" + file.size());
            exchange.sendResponseHeaders(header == null ? 200 : 206, method.equals("HEAD") || length == 0 ? -1 : length);
            if (method.equals("HEAD") || length == 0) return;
            try (OutputStream out = exchange.getResponseBody()) {
                long pos = range.start;
                while (pos <= range.end) {
                    if (ticket.entry.completed) {
                        Path local = ticket.entry.root.resolve(file.path()).normalize();
                        if (!local.startsWith(ticket.entry.root)) throw new IOException("Invalid file path");
                        try (FileChannel channel = FileChannel.open(local, StandardOpenOption.READ)) {
                            channel.position(pos);
                            ByteBuffer buffer = ByteBuffer.allocate(65536);
                            while (pos <= range.end) {
                                buffer.clear(); buffer.limit((int)Math.min(buffer.capacity(), range.end - pos + 1));
                                int n = channel.read(buffer); if (n <= 0) throw new EOFException();
                                out.write(buffer.array(), 0, n); pos += n;
                            }
                        }
                    } else {
                        long absolute = file.offset + pos;
                        int piece = Math.toIntExact(absolute / file.pieceLength);
                        byte[] bytes;
                        try { bytes = piece == firstIndex && firstPiece != null ? firstPiece : ticket.entry.piece(piece); }
                        catch (Exception ex) { throw new IOException("Playback piece unavailable", ex); }
                        int offset = (int)(absolute % file.pieceLength);
                        int count = (int)Math.min(bytes.length - offset, range.end - pos + 1);
                        if (count <= 0) throw new EOFException();
                        out.write(bytes, offset, count); pos += count;
                    }
                }
            }
        }
    }

    private static final String PLAYER_PAGE = """
            <!doctype html><html lang="en"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Download Manager Player</title>
            <style>
            body{margin:0;background:#171c28;color:#edf2fa;font:16px system-ui,sans-serif}
            main{max-width:1100px;margin:5vh auto;padding:16px}
            video{width:100%;max-height:75vh;background:#10141c;border-radius:10px}
            footer{display:flex;align-items:center;gap:16px;margin-top:12px}
            button{background:#405fd1;color:white;border:0;border-radius:6px;padding:9px 16px;cursor:pointer}
            </style><main><h1>Media player</h1><video id="media" controls autoplay playsinline></video>
            <footer><span id="status" role="status" aria-live="polite">Loading media…</span>
            <button id="retry" hidden>Retry</button></footer></main>
            <script>
            const media=document.getElementById('media'), statusEl=document.getElementById('status'), retry=document.getElementById('retry');
            const source=location.pathname.slice(0,-7); let resumeAt=0;
            function message(text, canRetry=false){statusEl.textContent=text;retry.hidden=!canRetry;}
            media.addEventListener('waiting',()=>message('Buffering torrent pieces…',true));
            media.addEventListener('stalled',()=>message('Waiting for torrent data…',true));
            media.addEventListener('seeking',()=>message('Loading requested position…',true));
            media.addEventListener('playing',()=>message('Playing'));
            media.addEventListener('canplay',()=>message('Ready'));
            media.addEventListener('error',()=>message('Media unavailable or unsupported by this browser.',true));
            media.addEventListener('loadedmetadata',()=>{if(resumeAt>0){media.currentTime=resumeAt;resumeAt=0;}});
            retry.addEventListener('click',()=>{resumeAt=media.currentTime||0;message('Retrying…');media.src=source+'?retry='+Date.now();media.load();media.play().catch(()=>{});});
            media.src=source;
            </script></html>
            """;

    public static ByteRange parseRange(String header, long size) {
        if (size < 0) throw new IllegalArgumentException();
        if (header == null) return new ByteRange(0, size - 1);
        if (size == 0 || !header.matches("bytes=\\d*-\\d*")) throw new IllegalArgumentException();
        String[] parts = header.substring(6).split("-", -1);
        try {
            long start, end;
            if (parts[0].isEmpty()) {
                long suffix = Long.parseLong(parts[1]); if (suffix <= 0) throw new IllegalArgumentException();
                start = Math.max(0, size - suffix); end = size - 1;
            } else {
                start = Long.parseLong(parts[0]); end = parts[1].isEmpty() ? size - 1 : Math.min(size - 1, Long.parseLong(parts[1]));
            }
            if (start >= size || end < start) throw new IllegalArgumentException();
            return new ByteRange(start, end);
        } catch (NumberFormatException ex) { throw new IllegalArgumentException(ex); }
    }

    private static boolean mediaType(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.matches(".*\\.(mp4|m4v|webm|mkv|avi|mov|mp3|m4a|aac|ogg|opus|wav|flac)$");
    }
    @Override public synchronized void close() {
        entries.values().forEach(e -> e.detach(false)); entries.clear(); tickets.clear();
        if (server != null) server.stop(0); workers.shutdownNow();
    }
}
