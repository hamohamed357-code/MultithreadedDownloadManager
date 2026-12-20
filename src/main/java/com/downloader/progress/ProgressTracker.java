package com.downloader.progress;

import com.downloader.model.Download;
import com.downloader.model.DownloadStatus;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe real-time progress, speed, and ETA tracker across all downloads.
 */
public class ProgressTracker {

    private final Map<String, SpeedCalculator> calculators = new ConcurrentHashMap<>();

    public void registerDownload(Download download) {
        if (download != null) {
            calculators.computeIfAbsent(download.getId(), id -> new SpeedCalculator());
        }
    }

    public void onBytesDownloaded(Download download, long bytesDelta) {
        if (download == null || bytesDelta <= 0) {
            return;
        }
        SpeedCalculator calc = calculators.computeIfAbsent(download.getId(), id -> new SpeedCalculator());
        calc.recordBytes(bytesDelta);
        download.addDownloadedBytes(bytesDelta);
        refreshMetrics(download, calc);
    }

    public void refreshMetrics(Download download) {
        if (download == null) {
            return;
        }
        SpeedCalculator calc = calculators.get(download.getId());
        refreshMetrics(download, calc);
    }

    private void refreshMetrics(Download download, SpeedCalculator calc) {
        if (download.isTorrent()) return;
        DownloadStatus status = download.getStatus();
        if (status != DownloadStatus.DOWNLOADING && status != DownloadStatus.RETRYING) {
            download.setCurrentSpeedBytesPerSec(0.0);
            download.setEstimatedRemainingSeconds(-1L);
            return;
        }

        double speed = calc != null ? calc.getSpeedBytesPerSecond() : 0.0;
        download.setCurrentSpeedBytesPerSec(speed);

        long totalSize = download.getTotalSize();
        long downloadedSize = download.getDownloadedSize();
        if (totalSize > 0 && speed > 0.0) {
            long remainingBytes = Math.max(0L, totalSize - downloadedSize);
            long etaSeconds = (long) Math.ceil(remainingBytes / speed);
            download.setEstimatedRemainingSeconds(etaSeconds);
        } else {
            download.setEstimatedRemainingSeconds(-1L);
        }
    }

    public void resetSpeed(Download download) {
        if (download == null) {
            return;
        }
        SpeedCalculator calc = calculators.get(download.getId());
        if (calc != null) {
            calc.reset();
        }
        download.setCurrentSpeedBytesPerSec(0.0);
        download.setEstimatedRemainingSeconds(-1L);
    }

    public void unregisterDownload(String downloadId) {
        if (downloadId != null) {
            calculators.remove(downloadId);
        }
    }

    public double getTotalActiveSpeed(Collection<Download> downloads) {
        if (downloads == null) {
            return 0.0;
        }
        double total = 0.0;
        for (Download d : downloads) {
            if (d.getStatus() == DownloadStatus.DOWNLOADING || d.getStatus() == DownloadStatus.RETRYING) {
                refreshMetrics(d);
                total += d.getCurrentSpeedBytesPerSec();
            }
        }
        return total;
    }

    public static double calculatePercentage(long downloadedBytes, long totalBytes) {
        if (totalBytes <= 0) {
            return 0.0;
        }
        double pct = (downloadedBytes * 100.0) / totalBytes;
        return Math.max(0.0, Math.min(100.0, pct));
    }

    public static long calculateEtaSeconds(long remainingBytes, double speedBytesPerSec) {
        if (remainingBytes < 0 || speedBytesPerSec <= 0.0) {
            return -1L;
        }
        return (long) Math.ceil(remainingBytes / speedBytesPerSec);
    }
}
