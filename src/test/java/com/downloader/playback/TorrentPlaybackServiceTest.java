package com.downloader.playback;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TorrentPlaybackServiceTest {
    @Test void parsesSeekRanges() {
        assertEquals(new TorrentPlaybackService.ByteRange(0, 99), TorrentPlaybackService.parseRange(null, 100));
        assertEquals(new TorrentPlaybackService.ByteRange(20, 39), TorrentPlaybackService.parseRange("bytes=20-39", 100));
        assertEquals(new TorrentPlaybackService.ByteRange(90, 99), TorrentPlaybackService.parseRange("bytes=-10", 100));
        assertEquals(new TorrentPlaybackService.ByteRange(50, 99), TorrentPlaybackService.parseRange("bytes=50-", 100));
        assertThrows(IllegalArgumentException.class, () -> TorrentPlaybackService.parseRange("bytes=100-", 100));
        assertThrows(IllegalArgumentException.class, () -> TorrentPlaybackService.parseRange("bytes=0-1,4-5", 100));
    }
}
