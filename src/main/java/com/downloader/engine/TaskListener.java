package com.downloader.engine;

import com.downloader.model.Download;

public interface TaskListener {
    void onDownloadUpdated(Download download);
    void onPersistenceRequested(Download download);
    void onPeriodicPersistenceRequested(Download download);
    void onTaskFinished(ManagedDownloadTask task);
}
