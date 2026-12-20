package com.downloader.organization;

import java.time.*;

/** Converts the local time entered in scheduling dialogs. */
public final class DownloadSchedule {
    private DownloadSchedule() { }
    public static long parse(String text) {
        if (text == null || text.isBlank()) return 0;
        return LocalDateTime.parse(text.trim()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
    public static String format(long epochMs) {
        return epochMs <= 0 ? "" : Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
                .toLocalDateTime().withNano(0).toString();
    }
}
