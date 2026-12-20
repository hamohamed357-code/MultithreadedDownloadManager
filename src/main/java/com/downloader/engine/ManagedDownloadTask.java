package com.downloader.engine;

import com.downloader.model.Download;

/** Lifecycle shared by transfer engines and the queue. */
public interface ManagedDownloadTask extends Runnable {
    Download getDownload();
    void requestPause();
    void requestCancel();
}
