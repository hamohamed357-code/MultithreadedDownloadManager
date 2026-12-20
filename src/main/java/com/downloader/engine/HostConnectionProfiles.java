package com.downloader.engine;

import java.net.URI;
import java.util.Locale;

/** Keys throughput observations by host and port, without storing URL paths. */
public final class HostConnectionProfiles {
    private HostConnectionProfiles() { }
    public static String host(String url) {
        try {
            URI uri = URI.create(url);
            int port = uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
            return uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
        } catch (RuntimeException ex) { return ""; }
    }
}
