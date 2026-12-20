package com.downloader.engine.ftp;

import java.net.URI;

/** An anonymous FTP file URL. */
public record FtpSource(String host, int port, String path) {
    public static FtpSource parse(String value) {
        URI uri;
        try { uri = URI.create(value == null ? "" : value.trim()); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Enter a valid FTP URL."); }
        String path = uri.getPath();
        if (!"ftp".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || path == null || path.length() < 2
                || path.endsWith("/") || path.contains("\r") || path.contains("\n")
                || uri.getPort() == 0 || uri.getPort() > 65535)
            throw new IllegalArgumentException("Enter an anonymous FTP file URL without credentials, query or fragment.");
        return new FtpSource(uri.getHost(), uri.getPort() < 0 ? 21 : uri.getPort(), path);
    }
}
