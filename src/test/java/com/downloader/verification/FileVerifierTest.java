package com.downloader.verification;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.SegmentStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileVerifierTest {

    @TempDir
    Path tempDir;

    @Test
    void verifiesFileSizeAndSha256Checksum() throws IOException {
        byte[] content = "hello world".getBytes(StandardCharsets.UTF_8);
        // Known SHA-256 of "hello world"
        String expectedSha256 = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9";

        Path file = tempDir.resolve("hello.txt");
        Files.write(file, content);

        Download download = new Download("http://example.com/hello.txt", "hello.txt", tempDir.toString(), 2);
        download.setTotalSize(content.length);
        DownloadSegment s0 = new DownloadSegment(0, 0, 5);
        s0.setDownloadedBytes(6);
        s0.setStatus(SegmentStatus.COMPLETED);
        DownloadSegment s1 = new DownloadSegment(1, 6, 10);
        s1.setDownloadedBytes(5);
        s1.setStatus(SegmentStatus.COMPLETED);
        download.setSegments(List.of(s0, s1));
        download.recalculateDownloadedSize();

        FileVerifier verifier = new FileVerifier();
        FileVerifier.VerificationResult result = verifier.verify(download, file);

        assertTrue(result.isValid());
        assertEquals(content.length, result.getVerifiedSize());
        assertEquals(expectedSha256, result.getSha256());
        assertTrue(result.getMessage().contains("no expected checksum provided"));
    }

    @Test
    void detectsIncompleteFileSizeMismatch() throws IOException {
        byte[] partialContent = "hello".getBytes(StandardCharsets.UTF_8);
        Path file = tempDir.resolve("partial.txt");
        Files.write(file, partialContent);

        Download download = new Download("http://example.com/hello.txt", "partial.txt", tempDir.toString(), 1);
        download.setTotalSize(11L);
        DownloadSegment s0 = new DownloadSegment(0, 0, 10);
        s0.setDownloadedBytes(11);
        s0.setStatus(SegmentStatus.COMPLETED);
        download.setSegments(List.of(s0));

        FileVerifier verifier = new FileVerifier();
        FileVerifier.VerificationResult result = verifier.verify(download, file);

        assertFalse(result.isValid());
        assertTrue(result.getMessage().contains("does not match"));
    }

    @Test
    void detectsIncompleteSegment() throws IOException {
        byte[] content = "hello world".getBytes(StandardCharsets.UTF_8);
        Path file = tempDir.resolve("incomplete_seg.txt");
        Files.write(file, content);

        Download download = new Download("http://example.com/hello.txt", "incomplete_seg.txt", tempDir.toString(), 1);
        download.setTotalSize(content.length);
        DownloadSegment s0 = new DownloadSegment(0, 0, 10);
        s0.setDownloadedBytes(5);
        s0.setStatus(SegmentStatus.PAUSED);
        download.setSegments(List.of(s0));

        FileVerifier verifier = new FileVerifier();
        FileVerifier.VerificationResult result = verifier.verify(download, file);

        assertFalse(result.isValid());
        assertTrue(result.getMessage().contains("did not complete"));
    }
}
