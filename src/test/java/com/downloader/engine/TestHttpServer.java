package com.downloader.engine;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Embedded local HTTP test server simulating range-capable, non-range, flaky,
 * throttled, and misbehaving servers for automated JUnit 5 tests.
 */
public class TestHttpServer implements AutoCloseable {

    private static final Pattern RANGE_PATTERN = Pattern.compile("bytes=(\\d+)-(\\d*)");

    private final HttpServer server;
    private final List<String> recordedRangeHeaders = new CopyOnWriteArrayList<>();

    public TestHttpServer() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.setExecutor(Executors.newCachedThreadPool());
    }

    public void start() {
        server.start();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public String url(String path) {
        return "http://127.0.0.1:" + getPort() + path;
    }

    public List<String> getRecordedRangeHeaders() {
        return recordedRangeHeaders;
    }

    public void clearRecordedRangeHeaders() {
        recordedRangeHeaders.clear();
    }

    /**
     * Registers a range-capable endpoint with optional ETag, Content-Disposition, and per-chunk delay.
     */
    public void addRangeEndpoint(String path,
                                 byte[] payload,
                                 String eTag,
                                 String contentDisposition,
                                 long delayPerChunkMs,
                                 int chunkSize,
                                 CountDownLatch firstChunkSentLatch) {
        server.createContext(path, exchange -> {
            try (exchange) {
                String method = exchange.getRequestMethod();
                Headers respHeaders = exchange.getResponseHeaders();
                respHeaders.set("Accept-Ranges", "bytes");
                if (eTag != null) {
                    respHeaders.set("ETag", eTag);
                }
                if (contentDisposition != null) {
                    respHeaders.set("Content-Disposition", contentDisposition);
                }

                if ("HEAD".equalsIgnoreCase(method)) {
                    respHeaders.set("Content-Length", String.valueOf(payload.length));
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }

                String rangeHeader = exchange.getRequestHeaders().getFirst("Range");
                if (rangeHeader != null) {
                    recordedRangeHeaders.add(rangeHeader);
                    Matcher m = RANGE_PATTERN.matcher(rangeHeader.trim());
                    if (m.matches()) {
                        long start = Long.parseLong(m.group(1));
                        long end = m.group(2).isEmpty() ? (payload.length - 1L) : Long.parseLong(m.group(2));
                        if (start >= payload.length) {
                            respHeaders.set("Content-Range", "bytes */" + payload.length);
                            exchange.sendResponseHeaders(416, -1);
                            return;
                        }
                        end = Math.min(end, payload.length - 1L);
                        int len = (int) (end - start + 1);
                        respHeaders.set("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
                        exchange.sendResponseHeaders(206, len);
                        writeInChunks(exchange.getResponseBody(), payload, (int) start, len,
                                chunkSize, delayPerChunkMs, firstChunkSentLatch);
                        return;
                    }
                }

                exchange.sendResponseHeaders(200, payload.length);
                writeInChunks(exchange.getResponseBody(), payload, 0, payload.length,
                        chunkSize, delayPerChunkMs, firstChunkSentLatch);
            }
        });
    }

    /**
     * Registers an endpoint that does NOT support HTTP byte ranges (always serves 200 OK).
     */
    public void addNoRangeEndpoint(String path, byte[] payload, boolean advertiseFakeAcceptRanges) {
        server.createContext(path, exchange -> {
            try (exchange) {
                Headers respHeaders = exchange.getResponseHeaders();
                if (advertiseFakeAcceptRanges) {
                    respHeaders.set("Accept-Ranges", "bytes");
                } else {
                    respHeaders.set("Accept-Ranges", "none");
                }
                if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                    respHeaders.set("Content-Length", String.valueOf(payload.length));
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(payload);
                }
            }
        });
    }

    /**
     * Registers an endpoint that returns 206 on bytes=0-0 probe, but returns invalid Content-Range
     * on actual segment requests so we can verify fallback to single-stream download.
     */
    public void addInvalidRangeResponseEndpoint(String path, byte[] payload) {
        server.createContext(path, exchange -> {
            try (exchange) {
                Headers respHeaders = exchange.getResponseHeaders();
                respHeaders.set("Accept-Ranges", "bytes");
                if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                    respHeaders.set("Content-Length", String.valueOf(payload.length));
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                String rangeHeader = exchange.getRequestHeaders().getFirst("Range");
                if ("bytes=0-0".equals(rangeHeader)) {
                    respHeaders.set("Content-Range", "bytes 0-0/" + payload.length);
                    exchange.sendResponseHeaders(206, 1);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(payload, 0, 1);
                    }
                    return;
                }
                if (rangeHeader != null) {
                    // Return broken/mismatched Content-Range
                    respHeaders.set("Content-Range", "bytes 999999-999999/" + payload.length);
                    exchange.sendResponseHeaders(206, 1);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(0);
                    }
                    return;
                }
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(payload);
                }
            }
        });
    }

    /**
     * Registers an endpoint where requests for non-probe ranges fail N times with HTTP 503 before succeeding.
     */
    public void addFlakyRangeEndpoint(String path, byte[] payload, int failuresBeforeSuccess, AtomicInteger failureCounter) {
        server.createContext(path, exchange -> {
            try (exchange) {
                Headers respHeaders = exchange.getResponseHeaders();
                respHeaders.set("Accept-Ranges", "bytes");
                if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                    respHeaders.set("Content-Length", String.valueOf(payload.length));
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                String rangeHeader = exchange.getRequestHeaders().getFirst("Range");
                if ("bytes=0-0".equals(rangeHeader)) {
                    respHeaders.set("Content-Range", "bytes 0-0/" + payload.length);
                    exchange.sendResponseHeaders(206, 1);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(payload, 0, 1);
                    }
                    return;
                }
                if (rangeHeader != null) {
                    int attempt = failureCounter.incrementAndGet();
                    if (attempt <= failuresBeforeSuccess) {
                        exchange.sendResponseHeaders(503, -1);
                        return;
                    }
                    Matcher m = RANGE_PATTERN.matcher(rangeHeader.trim());
                    if (m.matches()) {
                        long start = Long.parseLong(m.group(1));
                        long end = m.group(2).isEmpty() ? (payload.length - 1L) : Long.parseLong(m.group(2));
                        end = Math.min(end, payload.length - 1L);
                        int len = (int) (end - start + 1);
                        respHeaders.set("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
                        exchange.sendResponseHeaders(206, len);
                        try (OutputStream os = exchange.getResponseBody()) {
                            os.write(payload, (int) start, len);
                        }
                        return;
                    }
                }
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(payload);
                }
            }
        });
    }

    public void addStatusEndpoint(String path, int statusCode) {
        server.createContext(path, exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(statusCode, -1);
            }
        });
    }

    public HttpServer getRawServer() {
        return server;
    }

    private static void writeInChunks(OutputStream os,
                                      byte[] data,
                                      int offset,
                                      int length,
                                      int chunkSize,
                                      long delayPerChunkMs,
                                      CountDownLatch firstChunkSentLatch) throws IOException {
        try (os) {
            if (chunkSize <= 0 || delayPerChunkMs <= 0) {
                os.write(data, offset, length);
                if (firstChunkSentLatch != null) {
                    firstChunkSentLatch.countDown();
                }
                return;
            }
            int remaining = length;
            int pos = offset;
            while (remaining > 0) {
                int toWrite = Math.min(chunkSize, remaining);
                os.write(data, pos, toWrite);
                os.flush();
                if (firstChunkSentLatch != null) {
                    firstChunkSentLatch.countDown();
                }
                pos += toWrite;
                remaining -= toWrite;
                if (remaining > 0) {
                    try {
                        Thread.sleep(delayPerChunkMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
