package com.downloader.util;

/**
 * Formats durations in seconds into readable remaining-time strings.
 */
public final class TimeFormatter {

    private TimeFormatter() {
    }

    public static String formatRemainingTime(long seconds) {
        if (seconds < 0) {
            return "--";
        }
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        long remSeconds = seconds % 60;
        if (minutes < 60) {
            return String.format("%dm %02ds", minutes, remSeconds);
        }
        long hours = minutes / 60;
        long remMinutes = minutes % 60;
        if (hours < 24) {
            return String.format("%dh %02dm", hours, remMinutes);
        }
        long days = hours / 24;
        long remHours = hours % 24;
        return String.format("%dd %02dh", days, remHours);
    }
}
