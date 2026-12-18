package com.downloader.util;

import java.util.Locale;

/**
 * Formats byte sizes and transfer speeds into human-readable strings.
 */
public final class SizeFormatter {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

    private SizeFormatter() {
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) {
            return "Unknown";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes;
        int unitIndex = 0;
        while (value >= 1024.0 && unitIndex < UNITS.length - 1) {
            value /= 1024.0;
            unitIndex++;
        }
        return String.format(Locale.US, "%.2f %s", value, UNITS[unitIndex]);
    }

    public static String formatSpeed(double bytesPerSecond) {
        if (bytesPerSecond <= 0.0) {
            return "--";
        }
        double value = bytesPerSecond;
        int unitIndex = 0;
        while (value >= 1024.0 && unitIndex < UNITS.length - 1) {
            value /= 1024.0;
            unitIndex++;
        }
        if (unitIndex == 0) {
            return String.format(Locale.US, "%.0f B/s", value);
        }
        return String.format(Locale.US, "%.2f %s/s", value, UNITS[unitIndex]);
    }
}
