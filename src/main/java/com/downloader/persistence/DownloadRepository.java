package com.downloader.persistence;

import com.downloader.model.Download;
import java.util.Collection;
import java.util.List;

public interface DownloadRepository {
    List<Download> loadDownloads();
    void saveDownloads(Collection<Download> downloads);
}
