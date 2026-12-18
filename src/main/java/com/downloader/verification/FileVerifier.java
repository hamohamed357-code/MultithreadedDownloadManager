package com.downloader.verification;

import com.downloader.model.Download;
import com.downloader.model.DownloadSegment;
import com.downloader.model.SegmentStatus;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * Verifies completed download files by checking segment completeness, byte counts,
 * disk file size, and computing the SHA-256 checksum.
 */
public class FileVerifier {

    private static final int BUFFER_SIZE = 64 * 1024;

    public VerificationResult verify(Download download, Path fileToVerify) {
        if (download == null || fileToVerify == null) {
            return VerificationResult.failure("Missing download or file path for verification.");
        }

        if (!Files.exists(fileToVerify) || !Files.isRegularFile(fileToVerify)) {
            return VerificationResult.failure("Downloaded file does not exist: " + fileToVerify);
        }

        List<DownloadSegment> segments = download.getSegmentsSnapshot();
        if (segments.isEmpty()) {
            return VerificationResult.failure("No download segments recorded for verification.");
        }

        long segmentSum = 0L;
        for (DownloadSegment segment : segments) {
            if (segment.getStatus() != SegmentStatus.COMPLETED) {
                return VerificationResult.failure("Segment " + segment.getIndex() + " did not complete.");
            }
            long expectedSegLen = segment.getExpectedLength();
            if (expectedSegLen >= 0 && segment.getDownloadedBytes() != expectedSegLen) {
                return VerificationResult.failure(String.format(
                        "Segment %d byte count mismatch: expected %d, downloaded %d.",
                        segment.getIndex(), expectedSegLen, segment.getDownloadedBytes()));
            }
            segmentSum += segment.getDownloadedBytes();
        }

        long actualFileSize;
        try {
            actualFileSize = Files.size(fileToVerify);
        } catch (IOException e) {
            return VerificationResult.failure("Could not read file size for verification: " + e.getMessage());
        }

        if (actualFileSize != segmentSum) {
            return VerificationResult.failure(String.format(
                    "File size on disk (%d bytes) does not match downloaded segment total (%d bytes).",
                    actualFileSize, segmentSum));
        }

        long expectedTotalSize = download.getTotalSize();
        if (expectedTotalSize >= 0 && actualFileSize != expectedTotalSize) {
            return VerificationResult.failure(String.format(
                    "File size (%d bytes) does not match expected remote file size (%d bytes).",
                    actualFileSize, expectedTotalSize));
        }

        String sha256;
        try {
            sha256 = computeSha256(fileToVerify);
        } catch (IOException e) {
            return VerificationResult.failure("Failed to compute SHA-256 checksum: " + e.getMessage());
        }

        String expectedSha = download.getExpectedSha256();
        if (expectedSha != null && !expectedSha.isBlank()) {
            if (!expectedSha.trim().equalsIgnoreCase(sha256)) {
                return new VerificationResult(false, actualFileSize, sha256,
                        "SHA-256 checksum mismatch! Expected " + expectedSha + " but got " + sha256);
            }
            return new VerificationResult(true, actualFileSize, sha256,
                    "Verified size (" + actualFileSize + " bytes) and SHA-256 checksum match.");
        }

        return new VerificationResult(true, actualFileSize, sha256,
                "Verified file size (" + actualFileSize + " bytes); SHA-256: " + sha256
                        + " (no expected checksum provided by server)");
    }

    public static String computeSha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }

        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }

        byte[] hash = digest.digest();
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    public static final class VerificationResult {
        private final boolean valid;
        private final long verifiedSize;
        private final String sha256;
        private final String message;

        public VerificationResult(boolean valid, long verifiedSize, String sha256, String message) {
            this.valid = valid;
            this.verifiedSize = verifiedSize;
            this.sha256 = sha256;
            this.message = message;
        }

        public static VerificationResult failure(String message) {
            return new VerificationResult(false, -1L, null, message);
        }

        public boolean isValid() {
            return valid;
        }

        public long getVerifiedSize() {
            return verifiedSize;
        }

        public String getSha256() {
            return sha256;
        }

        public String getMessage() {
            return message;
        }
    }
}
