package com.downloader;

import com.downloader.util.AppPaths;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Per-user process lock and localhost forwarding for activation and file-open requests. */
final class SingleInstance implements AutoCloseable {
    private static final long LOCK_OFFSET = 64L;
    private static final int PORT_BYTES = 16;
    private static final int SOCKET_TIMEOUT_MS = 3000;

    private final FileChannel channel;
    private final FileLock lock;
    private final ServerSocket server;

    private SingleInstance(FileChannel channel, FileLock lock, ServerSocket server) {
        this.channel = channel;
        this.lock = lock;
        this.server = server;
    }

    static SingleInstance acquireOrForward(String[] args, Consumer<List<Path>> requestHandler) throws IOException {
        return acquireOrForward(AppPaths.getAppDataDirectory().resolve("instance.lock"), args, requestHandler);
    }

    static SingleInstance acquireOrForward(Path lockPath, String[] args, Consumer<List<Path>> requestHandler) throws IOException {
        Path parent = lockPath.getParent();
        if (parent != null) Files.createDirectories(parent);
        FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock(LOCK_OFFSET, 1L, false);
        } catch (OverlappingFileLockException ex) {
            lock = null;
        }
        if (lock == null) {
            int port;
            try {
                port = readPortWithRetry(channel);
            } finally {
                channel.close();
            }
            forwardActivation(port, args);
            return null;
        }
        ServerSocket server;
        try {
            server = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
            byte[] portHeader = String.format(Locale.ROOT, "%-15d%n", server.getLocalPort())
                    .getBytes(StandardCharsets.US_ASCII);
            channel.write(ByteBuffer.wrap(portHeader), 0L);
            channel.force(true);
        } catch (IOException ex) {
            try { if (lock.isValid()) lock.release(); } catch (IOException suppressed) { ex.addSuppressed(suppressed); }
            try { channel.close(); } catch (IOException suppressed) { ex.addSuppressed(suppressed); }
            throw ex;
        }
        SingleInstance instance = new SingleInstance(channel, lock, server);
        Thread listener = new Thread(() -> instance.listen(requestHandler), "single-instance-ipc");
        listener.setDaemon(true);
        listener.start();
        return instance;
    }

    private static int readPortWithRetry(FileChannel channel) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(PORT_BYTES);
        for (int attempt = 0; attempt < 20; attempt++) {
            buffer.clear();
            int read = channel.read(buffer, 0L);
            if (read > 0) {
                String raw = new String(buffer.array(), 0, read, StandardCharsets.US_ASCII).trim();
                if (!raw.isEmpty()) {
                    try {
                        int port = Integer.parseInt(raw);
                        if (port > 0 && port <= 65535) return port;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            try {
                Thread.sleep(25L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for running instance port", ex);
            }
        }
        throw new IOException("Running instance port was unavailable");
    }

    private static void forwardActivation(int port, String[] args) throws IOException {
        String[] safeArgs = args != null ? args : new String[0];
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), SOCKET_TIMEOUT_MS);
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeInt(safeArgs.length);
            for (String arg : safeArgs) out.writeUTF(arg != null ? arg : "");
            out.flush();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            in.readBoolean();
        }
    }

    private void listen(Consumer<List<Path>> handler) {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(SOCKET_TIMEOUT_MS);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                int count = Math.max(0, Math.min(256, in.readInt()));
                List<Path> paths = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    String value = in.readUTF();
                    if (!value.isBlank()) paths.add(Path.of(value));
                }
                handler.accept(paths);
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                out.writeBoolean(true);
                out.flush();
            } catch (IOException ex) {
                if (!server.isClosed()) continue;
            }
        }
    }

    @Override
    public void close() throws IOException {
        IOException firstError = null;
        try { server.close(); } catch (IOException ex) { firstError = ex; }
        try { if (lock.isValid()) lock.release(); } catch (IOException ex) {
            if (firstError == null) firstError = ex; else firstError.addSuppressed(ex);
        }
        try { channel.close(); } catch (IOException ex) {
            if (firstError == null) firstError = ex; else firstError.addSuppressed(ex);
        }
        if (firstError != null) throw firstError;
    }
}
