package com.downloader.engine;

import com.downloader.model.Download;
import com.downloader.retry.RetryHandler;
import com.downloader.util.AppLogger;
import com.downloader.util.FileNameUtils;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP client built on java.net.http.HttpClient for probing server capabilities,
 * validating range responses, and opening cancellable download streams.
 */
public class HttpDownloadClient {

    private static final Logger LOG = AppLogger.getLogger(HttpDownloadClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String USER_AGENT = "MultithreadedDownloadManager/1.0";
    private static final Pattern CONTENT_RANGE_PATTERN =
            Pattern.compile("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTENT_RANGE_EMPTY_PATTERN =
            Pattern.compile("bytes\\s+\\*/(\\d+)", Pattern.CASE_INSENSITIVE);

    private final HttpClient httpClient;

    public HttpDownloadClient() {
        ExecutorService httpExecutor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "http-client-io");
            t.setDaemon(true);
            return t;
        });
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .executor(httpExecutor)
                .build();
    }

    /**
     * Validates URL syntax and ensures it uses HTTP or HTTPS.
     */
    public static URI validateAndParseUrl(String urlString) throws IllegalArgumentException {
        if (urlString == null || urlString.isBlank()) {
            throw new IllegalArgumentException("URL cannot be empty.");
        }
        String trimmed = urlString.trim();
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid URL syntax: " + e.getMessage(), e);
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Only HTTP and HTTPS URLs are supported.");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("URL must include a valid host name.");
        }
        return uri;
    }

    public ProbeResult probe(String urlString) {
        return probe(urlString, null);
    }

    /**
     * Probes the remote URL using HTTP HEAD followed by a verifying Range GET (bytes=0-0)
     * to determine accessibility, file size, file name, validators, and actual HTTP 206 range support.
     */
    public ProbeResult probe(String urlString, Consumer<CompletableFuture<?>> inFlightRegistrar) {
        URI uri;
        try {
            uri = validateAndParseUrl(urlString);
        } catch (IllegalArgumentException e) {
            return ProbeResult.failure(0, e.getMessage());
        }

        long contentLength = -1L;
        String eTag = null;
        String lastModified = null;
        String contentDisposition = null;
        String finalUrl = uri.toString();
        boolean headSucceeded = false;

        try {
            HttpRequest headReq = HttpRequest.newBuilder(uri)
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", USER_AGENT)
                    .build();

            HttpResponse<Void> headResp = sendCancellable(
                    headReq, HttpResponse.BodyHandlers.discarding(), inFlightRegistrar);
            int status = headResp.statusCode();
            finalUrl = headResp.uri() != null ? headResp.uri().toString() : finalUrl;

            if (status >= 200 && status < 300) {
                headSucceeded = true;
                HttpHeaders headers = headResp.headers();
                contentLength = parseContentLength(headers);
                eTag = headers.firstValue("ETag").orElse(null);
                lastModified = headers.firstValue("Last-Modified").orElse(null);
                contentDisposition = headers.firstValue("Content-Disposition").orElse(null);
            } else if (status == 404 || status == 401 || status == 403 || status == 410) {
                return ProbeResult.failure(status, "Server returned HTTP " + status + " for URL.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ProbeResult.failure(0, "Connection probe was interrupted.");
        } catch (CancellationException e) {
            return ProbeResult.failure(0, "Connection probe was cancelled.");
        } catch (Exception e) {
            LOG.log(Level.FINE, "HEAD probe failed for " + urlString + ", falling back to Range GET", e);
        }

        if (contentLength == 0L && headSucceeded) {
            String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
            return new ProbeResult(true, 200, finalUrl, fileName, 0L, false, eTag, lastModified, contentDisposition, null);
        }

        try {
            URI targetUri = URI.create(finalUrl);
            HttpRequest rangeGet = HttpRequest.newBuilder(targetUri)
                    .GET()
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", USER_AGENT)
                    .header("Range", "bytes=0-0")
                    .build();

            HttpResponse<InputStream> resp = sendCancellable(
                    rangeGet, HttpResponse.BodyHandlers.ofInputStream(), inFlightRegistrar);
            int status = resp.statusCode();
            finalUrl = resp.uri() != null ? resp.uri().toString() : finalUrl;
            HttpHeaders headers = resp.headers();

            if (eTag == null) {
                eTag = headers.firstValue("ETag").orElse(null);
            }
            if (lastModified == null) {
                lastModified = headers.firstValue("Last-Modified").orElse(null);
            }
            if (contentDisposition == null) {
                contentDisposition = headers.firstValue("Content-Disposition").orElse(null);
            }

            try (InputStream body = resp.body()) {
                if (status == 206) {
                    Optional<String> crHeader = headers.firstValue("Content-Range");
                    ContentRangeInfo crInfo = crHeader.map(HttpDownloadClient::parseContentRange).orElse(null);

                    boolean valid206 = crInfo != null && crInfo.start == 0 && crInfo.end == 0;
                    if (valid206) {
                        byte[] probeBuf = new byte[2];
                        int firstRead = body.read(probeBuf);
                        int extraRead = (firstRead >= 0) ? body.read(probeBuf, 0, 1) : -1;
                        if (firstRead == 1 && extraRead == -1) {
                            if (contentLength < 0 && crInfo.totalLength >= 0) {
                                contentLength = crInfo.totalLength;
                            }
                            String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                            return new ProbeResult(true, status, finalUrl, fileName, contentLength, true,
                                    eTag, lastModified, contentDisposition, null);
                        } else if (crInfo.totalLength == 0) {
                            String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                            return new ProbeResult(true, status, finalUrl, fileName, 0L, false,
                                    eTag, lastModified, contentDisposition, null);
                        } else {
                            LOG.warning("Server returned 206 for bytes=0-0 but body length mismatched; disabling range support.");
                        }
                    } else {
                        LOG.warning("Server returned 206 without a valid Content-Range header; disabling range support.");
                    }

                    if (contentLength < 0 && crInfo != null && crInfo.totalLength >= 0) {
                        contentLength = crInfo.totalLength;
                    }
                    String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                    return new ProbeResult(true, status, finalUrl, fileName, contentLength, false,
                            eTag, lastModified, contentDisposition, null);

                } else if (status == 200) {
                    if (contentLength < 0) {
                        contentLength = parseContentLength(headers);
                    }
                    String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                    return new ProbeResult(true, status, finalUrl, fileName, contentLength, false,
                            eTag, lastModified, contentDisposition, null);

                } else if (status == 416) {
                    Optional<String> crHeader = headers.firstValue("Content-Range");
                    if (crHeader.isPresent()) {
                        Matcher emptyMatcher = CONTENT_RANGE_EMPTY_PATTERN.matcher(crHeader.get().trim());
                        if (emptyMatcher.matches()) {
                            long total = Long.parseLong(emptyMatcher.group(1));
                            if (total == 0L) {
                                String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                                return new ProbeResult(true, 200, finalUrl, fileName, 0L, false,
                                        eTag, lastModified, contentDisposition, null);
                            }
                        }
                    }
                    if (headSucceeded) {
                        String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                        return new ProbeResult(true, 200, finalUrl, fileName, contentLength, false,
                                eTag, lastModified, contentDisposition, null);
                    }
                    return ProbeResult.failure(status, "Server returned HTTP 416 Range Not Satisfiable.");
                } else {
                    if (headSucceeded && (status == 405 || status == 501)) {
                        String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                        return new ProbeResult(true, 200, finalUrl, fileName, contentLength, false,
                                eTag, lastModified, contentDisposition, null);
                    }
                    return ProbeResult.failure(status, "Server returned HTTP " + status + ".");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ProbeResult.failure(0, "Connection probe was interrupted.");
        } catch (CancellationException e) {
            return ProbeResult.failure(0, "Connection probe was cancelled.");
        } catch (Exception e) {
            if (headSucceeded) {
                LOG.log(Level.WARNING, "Range verification failed after HEAD succeeded; using single-stream fallback", e);
                String fileName = FileNameUtils.resolveFileName(finalUrl, contentDisposition);
                return new ProbeResult(true, 200, finalUrl, fileName, contentLength, false,
                        eTag, lastModified, contentDisposition, null);
            }
            return ProbeResult.failure(0, "Unable to reach server: " + e.getMessage());
        }
    }

    public ResumeValidationResult validateForResume(Download download) {
        return validateForResume(download, null);
    }

    /**
     * Checks whether the remote resource is still compatible with saved partial download state.
     */
    public ResumeValidationResult validateForResume(Download download, Consumer<CompletableFuture<?>> inFlightRegistrar) {
        ProbeResult probe = probe(download.getUrl(), inFlightRegistrar);
        if (!probe.isAccessible()) {
            return new ResumeValidationResult(ResumeCompatibility.UNREACHABLE, probe, probe.getErrorMessage());
        }

        if (download.geteTag() != null && probe.getETag() != null
                && !download.geteTag().equals(probe.getETag())) {
            return new ResumeValidationResult(ResumeCompatibility.RESOURCE_CHANGED, probe,
                    "Remote file ETag changed since download was paused.");
        }
        if (download.getLastModified() != null && probe.getLastModified() != null
                && !download.getLastModified().equals(probe.getLastModified())) {
            return new ResumeValidationResult(ResumeCompatibility.RESOURCE_CHANGED, probe,
                    "Remote file Last-Modified timestamp changed since download was paused.");
        }
        if (download.getTotalSize() > 0 && probe.getContentLength() > 0
                && download.getTotalSize() != probe.getContentLength()) {
            return new ResumeValidationResult(ResumeCompatibility.RESOURCE_CHANGED, probe,
                    "Remote file size changed since download was paused.");
        }
        return new ResumeValidationResult(ResumeCompatibility.COMPATIBLE, probe, null);
    }

    public HttpResponse<InputStream> openRangeStream(String url, long startByte, long endByte, long expectedTotalSize)
            throws IOException, InterruptedException {
        return openRangeStream(url, startByte, endByte, expectedTotalSize, null);
    }

    /**
     * Opens a byte-range GET stream and validates HTTP 206 and Content-Range headers.
     */
    public HttpResponse<InputStream> openRangeStream(String url,
                                                     long startByte,
                                                     long endByte,
                                                     long expectedTotalSize,
                                                     Consumer<CompletableFuture<?>> inFlightRegistrar)
            throws IOException, InterruptedException {
        URI uri = validateAndParseUrl(url);
        String rangeHeader = endByte >= startByte
                ? ("bytes=" + startByte + "-" + endByte)
                : ("bytes=" + startByte + "-");

        HttpRequest request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Range", rangeHeader)
                .build();

        HttpResponse<InputStream> response = sendCancellable(
                request, HttpResponse.BodyHandlers.ofInputStream(), inFlightRegistrar);
        int status = response.statusCode();

        if (status == 200) {
            closeQuietly(response.body());
            throw new RangeNotSupportedException("Server returned HTTP 200 instead of 206 Partial Content.");
        }

        if (status != 206) {
            closeQuietly(response.body());
            throw new RetryHandler.HttpStatusException(status, "Unexpected HTTP status " + status + " for range request.");
        }

        Optional<String> contentRangeOpt = response.headers().firstValue("Content-Range");
        if (contentRangeOpt.isEmpty()) {
            closeQuietly(response.body());
            throw new RangeNotSupportedException("Missing Content-Range header in HTTP 206 response.");
        }

        ContentRangeInfo cr = parseContentRange(contentRangeOpt.get());
        if (cr == null) {
            closeQuietly(response.body());
            throw new RangeNotSupportedException("Invalid Content-Range header: " + contentRangeOpt.get());
        }

        if (cr.start != startByte || (endByte >= startByte && cr.end != endByte)) {
            closeQuietly(response.body());
            throw new RangeNotSupportedException(
                    "Mismatched Content-Range: expected " + startByte + "-" + endByte + " but got " + cr.start + "-" + cr.end);
        }

        if (expectedTotalSize > 0 && cr.totalLength > 0 && cr.totalLength != expectedTotalSize) {
            closeQuietly(response.body());
            throw new RetryHandler.NonRetryableDownloadException(
                    "Remote file total size changed during download (expected " + expectedTotalSize + ", got " + cr.totalLength + ").");
        }

        return response;
    }

    public HttpResponse<InputStream> openFullStream(String url) throws IOException, InterruptedException {
        return openFullStream(url, null);
    }

    /**
     * Opens a standard full-file GET stream (single-stream fallback or unknown length).
     */
    public HttpResponse<InputStream> openFullStream(String url, Consumer<CompletableFuture<?>> inFlightRegistrar)
            throws IOException, InterruptedException {
        URI uri = validateAndParseUrl(url);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .build();

        HttpResponse<InputStream> response = sendCancellable(
                request, HttpResponse.BodyHandlers.ofInputStream(), inFlightRegistrar);
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            closeQuietly(response.body());
            throw new RetryHandler.HttpStatusException(status, "Server returned HTTP " + status + ".");
        }
        return response;
    }

    private <T> HttpResponse<T> sendCancellable(HttpRequest request,
                                                HttpResponse.BodyHandler<T> handler,
                                                Consumer<CompletableFuture<?>> inFlightRegistrar)
            throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<T>> future = httpClient.sendAsync(request, handler);
        if (inFlightRegistrar != null) {
            inFlightRegistrar.accept(future);
        }
        try {
            return future.get();
        } catch (CancellationException e) {
            throw new IOException("HTTP request was cancelled.", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException ioEx) {
                throw ioEx;
            }
            if (cause instanceof InterruptedException intEx) {
                Thread.currentThread().interrupt();
                throw intEx;
            }
            throw new IOException("HTTP request failed: " + (cause != null ? cause.getMessage() : e.getMessage()), cause);
        }
    }

    public static long parseContentLength(HttpHeaders headers) {
        Optional<String> value = headers.firstValue("Content-Length");
        if (value.isEmpty()) {
            return -1L;
        }
        try {
            long parsed = Long.parseLong(value.get().trim());
            return parsed >= 0 ? parsed : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public static ContentRangeInfo parseContentRange(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        Matcher matcher = CONTENT_RANGE_PATTERN.matcher(header.trim());
        if (!matcher.matches()) {
            return null;
        }
        try {
            long start = Long.parseLong(matcher.group(1));
            long end = Long.parseLong(matcher.group(2));
            String totalStr = matcher.group(3);
            long total = "*".equals(totalStr) ? -1L : Long.parseLong(totalStr);
            if (start > end) {
                return null;
            }
            return new ContentRangeInfo(start, end, total);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void closeQuietly(InputStream is) {
        if (is != null) {
            try {
                is.close();
            } catch (IOException ignored) {
            }
        }
    }

    public static final class ContentRangeInfo {
        public final long start;
        public final long end;
        public final long totalLength;

        public ContentRangeInfo(long start, long end, long totalLength) {
            this.start = start;
            this.end = end;
            this.totalLength = totalLength;
        }
    }

    public static final class ProbeResult {
        private final boolean accessible;
        private final int statusCode;
        private final String finalUrl;
        private final String fileName;
        private final long contentLength;
        private final boolean rangeSupported;
        private final String eTag;
        private final String lastModified;
        private final String contentDisposition;
        private final String errorMessage;

        public ProbeResult(boolean accessible, int statusCode, String finalUrl, String fileName,
                           long contentLength, boolean rangeSupported, String eTag,
                           String lastModified, String contentDisposition, String errorMessage) {
            this.accessible = accessible;
            this.statusCode = statusCode;
            this.finalUrl = finalUrl;
            this.fileName = fileName;
            this.contentLength = contentLength;
            this.rangeSupported = rangeSupported;
            this.eTag = eTag;
            this.lastModified = lastModified;
            this.contentDisposition = contentDisposition;
            this.errorMessage = errorMessage;
        }

        public static ProbeResult failure(int statusCode, String errorMessage) {
            return new ProbeResult(false, statusCode, null, null, -1L, false, null, null, null, errorMessage);
        }

        public boolean isAccessible() {
            return accessible;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public String getFinalUrl() {
            return finalUrl;
        }

        public String getFileName() {
            return fileName;
        }

        public long getContentLength() {
            return contentLength;
        }

        public boolean isRangeSupported() {
            return rangeSupported;
        }

        public String getETag() {
            return eTag;
        }

        public String getLastModified() {
            return lastModified;
        }

        public String getContentDisposition() {
            return contentDisposition;
        }

        public String getErrorMessage() {
            return errorMessage;
        }
    }

    public enum ResumeCompatibility {
        COMPATIBLE,
        RESOURCE_CHANGED,
        UNREACHABLE
    }

    public static final class ResumeValidationResult {
        private final ResumeCompatibility compatibility;
        private final ProbeResult probeResult;
        private final String message;

        public ResumeValidationResult(ResumeCompatibility compatibility, ProbeResult probeResult, String message) {
            this.compatibility = compatibility;
            this.probeResult = probeResult;
            this.message = message;
        }

        public ResumeCompatibility getCompatibility() {
            return compatibility;
        }

        public ProbeResult getProbeResult() {
            return probeResult;
        }

        public String getMessage() {
            return message;
        }
    }

    /**
     * Thrown when a server claims or was expected to honor byte ranges but returns 200 or invalid Content-Range.
     */
    public static class RangeNotSupportedException extends RetryHandler.NonRetryableDownloadException {
        public RangeNotSupportedException(String message) {
            super(message);
        }
    }
}
