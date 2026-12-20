package com.downloader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SingleInstanceTest {

    @TempDir
    Path tempDir;

    @Test
    void forwardsActivationAndFilesOverLoopbackSocketWithoutRequestFile() throws Exception {
        Path lockFile = tempDir.resolve("instance.lock");
        BlockingQueue<List<Path>> received = new LinkedBlockingQueue<>();

        try (SingleInstance primary = SingleInstance.acquireOrForward(lockFile, new String[0], received::add)) {
            assertNotNull(primary);
            assertTrue(Files.exists(lockFile));
            assertFalse(Files.exists(tempDir.resolve("activation.request")));

            assertNull(SingleInstance.acquireOrForward(lockFile, new String[0], received::add));
            List<Path> emptyActivation = received.poll(3, TimeUnit.SECONDS);
            assertNotNull(emptyActivation);
            assertTrue(emptyActivation.isEmpty());

            Path torrentA = tempDir.resolve("sample one.torrent");
            Path torrentB = tempDir.resolve("sample two.torrent");
            assertNull(SingleInstance.acquireOrForward(
                    lockFile,
                    new String[]{torrentA.toString(), "   ", torrentB.toString()},
                    received::add));
            List<Path> fileActivation = received.poll(3, TimeUnit.SECONDS);
            assertEquals(List.of(torrentA, torrentB), fileActivation);
            assertFalse(Files.exists(tempDir.resolve("activation.request")));
        }

        try (SingleInstance reacquired = SingleInstance.acquireOrForward(lockFile, new String[0], received::add)) {
            assertNotNull(reacquired);
        }
    }
}
