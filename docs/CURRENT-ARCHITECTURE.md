# Current architecture

## Components

```text
Swing UI / browser link inbox / discovery
                 |
          DownloadManager
                 |
       DownloadQueue + engine registry
          /                    \
    HTTP task               Torrent task
      |                         |
 range workers             shared native session
 connection budget         per-transfer handles
 bandwidth limiter         verified piece playback
          \                    /
           download state and metrics
                      |
            SQLite + settings JSON
```

The manager owns task lifecycle, scheduling, persistence and settings. The registry selects a task adapter using the stored source type. The queue orders ready tasks by priority, preserves insertion order for ties, and respects scheduled start times.

`Main` acquires a per user single instance lock before constructing the manager. Later launches forward activation and file open arguments over loopback to the existing process. The main window can hide to the system tray while manager tasks continue; an explicit quit saves state and shuts down the manager.

## HTTP transfers

The client probes range support and validates responses. Workers write to separate offsets in a partial file. Large transfers can be divided into more segments than active workers. Adaptive concurrency samples throughput every two seconds and increases its target until a gain is too small or the configured ceiling is reached. Shared budgets limit connections globally and per original source host. A bandwidth limiter controls aggregate HTTP throughput.

Pause closes active streams and records progress. Resume validates remote metadata before reusing partial data. Completed files are checked for size and hashed before promotion. Mirrors require an expected SHA-256. Optional parallel mirrors are probed for matching length and range support before workers use them. A failed mixed transfer restarts from the primary, then falls back to individual mirrors.

Idle workers can take an unwritten tail from an active range. Segment writes and splitting coordinate on the segment lock. Host throughput targets are remembered in settings. Shared disk reservations account for outstanding HTTP transfers, and bandwidth limits can be applied globally and per download. Metalink import supplies HTTP URLs and SHA-256 values to the same engine.

## FTP transfers

The FTP adapter uses Apache Commons Net for anonymous binary transfers. It writes a single stream to a partial file and shares the bandwidth and disk budgets with HTTP. Resume requires matching server size and modification time and acceptance of the restart offset. Completed files use the same verification and history as HTTP downloads.

## Torrent transfers and playback

A shared libtorrent session owns native handles for individual transfers. Tasks track metadata, selected files, peers and resume data. Timed seeding is optional and limited to three completed transfers. A loopback playback service serves media ranges from verified pieces and requests missing pieces with deadlines. Playback depends on an active session and compatible browser codecs.

Torrent scheduling has an additional active-download cap. The native session enforces the combined upload limit. Optional seeding stops at the first time or upload-ratio limit reached. Magnet selection uses upload-only mode until the user chooses files. Rechecking starts a fresh native scan with downloading disabled and leaves incomplete files paused.

The browser player provides buffering and seek feedback. Concurrent requests for the same piece share a native read and release its deadline when the last reader finishes. Direct media URLs remain available to other players.

## Discovery and intake

The Stremio adapter requests user-configured manifests, searchable catalogs and streams. Supported direct URLs and torrent hashes enter the same queue. The optional Chromium extension passes links to the packaged native host. The host writes an inbox entry that the desktop application consumes.

Discovery results carry source kind, provider attribution and available quality, language, size and seed information. The UI supports episode selection and cancellation. A local JSON fixture provider implements the same discovery interface for deterministic tests.

HTTP discovery downloads retain the selected provider, video ID and result metadata. When an HTTP request reports an expired or unavailable link, the task requests fresh results once and accepts only a unique matching result with a different URL. Existing partial data is retained unless the user opted into restarting it. A replacement is probed before any partial file is removed.

## Storage

SQLite holds transfer documents and separate torrent metadata and resume blobs. Writes are transactional. The first load migrates legacy JSON and retains a backup. Settings remain in a separate JSON file. Downloaded data stays in the user's chosen destination.

## Delivery boundaries

Windows x64 is the tested application-image target. Linux and macOS x64 native artifacts have build profiles, with runtime validation still needed. Browser registration is manual. MSI packaging scripts require WiX Toolset 3. Installation and upgrade testing and signing remain open.
