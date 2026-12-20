package com.downloader.engine.torrent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/** Loads the native binary bundled for the current x64 platform. */
public final class TorrentRuntime {
    private static boolean prepared;
    private TorrentRuntime() { }

    public static boolean isSupported() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return (arch.equals("amd64") || arch.equals("x86_64"))
                && (os.contains("windows") || os.contains("linux") || os.contains("mac"));
    }

    public static synchronized void prepare() throws IOException {
        if (prepared) return;
        if (System.getProperty("jlibtorrent.jni.path") != null) {
            prepared = true;
            return;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!isSupported()) throw new IOException("Torrent support requires a supported x64 platform.");
        String binary = os.contains("windows") ? "jlibtorrent-1.2.0.18.dll"
                : os.contains("mac") ? "libjlibtorrent-1.2.0.18.dylib" : "libjlibtorrent-1.2.0.18.so";
        String resource = "/lib/x86_64/" + binary;
        try (InputStream input = TorrentRuntime.class.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("The torrent runtime for this platform is missing. Build with the matching Maven profile.");
            Path directory = Files.createTempDirectory("download-manager-torrent-");
            Path library = directory.resolve(binary);
            Files.copy(input, library, StandardCopyOption.REPLACE_EXISTING);
            directory.toFile().deleteOnExit();
            library.toFile().deleteOnExit();
            System.setProperty("jlibtorrent.jni.path", library.toAbsolutePath().toString());
        }
        prepared = true;
    }
}
