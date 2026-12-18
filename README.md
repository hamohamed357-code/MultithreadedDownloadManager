# Multithreaded Download Manager

A Java 17 Swing desktop application for downloading files over HTTP and HTTPS using parallel byte-range streams, real-time progress and speed tracking, persistent pause/resume recovery, automatic retries, queue management, and SHA-256 verification.

---

## 1. Project Overview

**Multithreaded Download Manager** accelerates file downloads by splitting remote resources into contiguous byte-range segments and fetching them concurrently via Java's `java.net.http.HttpClient` and `ExecutorService` thread pools. Before starting parallel transfers, the engine probes the remote server with HTTP `HEAD` and a verifying `Range: bytes=0-0` request to confirm real `206 Partial Content` support; if the server does not honor byte ranges, it automatically falls back to a safe single-stream download.

---

## 2. Main Features

- **Parallel Byte-Range Downloading**: Configurable 1 to 16 worker threads per download (default: 4) writing concurrently to disjoint byte offsets in a `.part` temporary file via Java NIO `FileChannel`.
- **Automatic Single-Stream Fallback**: Verifies actual HTTP `206 Partial Content` and `Content-Range` behavior rather than trusting `Accept-Ranges` alone, seamlessly falling back to single-threaded streaming when unsupported or invalid.
- **Real-Time Progress & ETA**: Thread-safe rolling-window speed calculation (`KB/s`, `MB/s`), percentage completion, active thread count, and estimated time remaining.
- **True Pause & Resume**: Safely interrupts active HTTP worker streams, preserves `.part` data and segment offsets, and resumes only incomplete segments—both within the same session and across application restarts.
- **Persistent State & Settings**: Atomic Jackson JSON persistence for download tasks, segment state, ETag/Last-Modified validators, and user preferences.
- **Automatic Retry with Exponential Backoff**: Retries transient network/server errors (timeouts, connection resets, HTTP `408`/`429`/`5xx`) up to the configured limit while preserving completed segments.
- **Concurrent Download Queue**: FIFO scheduling with configurable maximum simultaneous downloads (default: 3) where pausing or cancelling one item never disrupts others.
- **Completion Verification**: Validates segment completeness, exact disk file size against remote length, and computes SHA-256 checksums before moving `.part` files to their final destination.
- **Modern Swing Desktop UI**: Clean header, interactive `JTable` with custom progress bar and color-coded status renderers, context menu, Add Download dialog with asynchronous URL probing, Settings dialog, and Windows Explorer / Desktop integration.

---

## 3. Technologies Used

- **Language**: Java 17 (`java.net.http.HttpClient`, Java NIO `FileChannel`, `RandomAccessFile`, `java.util.concurrent`, `java.util.logging`)
- **GUI**: Java Swing (`JFrame`, `JTable`, `JDialog`, `SwingWorker`, `Timer`)
- **Build Tool**: Apache Maven (`maven-compiler-plugin`, `maven-surefire-plugin`, `maven-shade-plugin`)
- **Persistence**: Jackson (`jackson-databind`, `jackson-datatype-jsr310`)
- **Testing**: JUnit 5 (`junit-jupiter`) + embedded `com.sun.net.httpserver.HttpServer`

---

## 4. Project Architecture

```text
src/main/java/com/downloader/
├── Main.java                       # Application entry point, Look & Feel, shutdown hook
├── ui/
│   ├── MainFrame.java              # Main window, toolbar, JTable, renderers, footer stats
│   ├── DownloadTableModel.java     # Swing TableModel backed by Download snapshots
│   ├── AddDownloadDialog.java      # URL validation, async probe, folder & thread selector
│   └── SettingsDialog.java         # Application settings editor
├── manager/
│   ├── DownloadManager.java        # Central lifecycle, queue, persistence & UI coordinator
│   └── DownloadQueue.java          # Thread-safe FIFO queue & concurrency limiter
├── engine/
│   ├── DownloadTask.java           # Per-download orchestrator (probe, split, workers, verify)
│   ├── DownloadWorker.java         # Segment worker with stream I/O and retry loop
│   ├── DownloadSplitter.java       # Non-overlapping byte-range partitioning
│   └── HttpDownloadClient.java     # HEAD/Range probing, validation & stream opening
├── model/
│   ├── Download.java               # Download task model & thread-safe snapshot copy
│   ├── DownloadSegment.java        # Byte-range segment state & progress
│   ├── DownloadStatus.java         # Lifecycle enum (Queued..Completed/Failed/Cancelled)
│   ├── SegmentStatus.java          # Segment enum (PENDING..COMPLETED/FAILED)
│   └── DownloadSettings.java       # Configurable defaults and runtime limits
├── progress/
│   ├── ProgressTracker.java        # Cross-download byte aggregation, speed & ETA
│   └── SpeedCalculator.java        # Thread-safe rolling time-window throughput meter
├── persistence/
│   ├── DownloadStateManager.java   # Atomic JSON persistence & corruption recovery
│   └── SettingsManager.java        # Settings JSON persistence
├── retry/
│   └── RetryHandler.java           # Retry eligibility & exponential backoff timing
├── verification/
│   └── FileVerifier.java           # Segment, byte-size & SHA-256 verification
└── util/
    ├── AppLogger.java              # Console + rotating file logger (java.util.logging)
    ├── AppPaths.java               # App data, logs & default download directory paths
    ├── FileNameUtils.java          # Content-Disposition/URL parsing & filename collision safety
    ├── SizeFormatter.java          # Human-readable byte and speed formatting
    └── TimeFormatter.java          # Human-readable remaining time formatting
```

---

## 5. Package Descriptions

- `com.downloader.model`: Thread-safe domain entities representing downloads, byte segments, statuses, and application settings.
- `com.downloader.engine`: HTTP capability probing, byte-range splitting, `FileChannel` positional writes, worker execution, and automatic single-stream fallback.
- `com.downloader.manager`: Thread-safe queue scheduling (`DownloadQueue`) and overall download lifecycle orchestration (`DownloadManager`).
- `com.downloader.progress`: Rolling-window speed calculation and ETA computation across active downloads.
- `com.downloader.retry`: Transient vs. permanent error classification and interruptible exponential backoff delays.
- `com.downloader.persistence`: Jackson-based JSON serialization using temp-file + atomic move writes and `.bak` fallback recovery.
- `com.downloader.verification`: Post-download verification of all segments, file size on disk, and SHA-256 digest computation.
- `com.downloader.ui`: Swing desktop GUI, custom cell renderers, and non-blocking `SwingWorker` interactions.
- `com.downloader.util`: Logging configuration, platform data directories, formatting helpers, and filename sanitization.

---

## 6. How Multithreading Works

1. `DownloadQueue` uses an `ExecutorService` to run up to `maxSimultaneousDownloads` active `DownloadTask` instances concurrently.
2. Each `DownloadTask` creates a dedicated worker pool sized to its incomplete segments (1 to 16 threads).
3. Every `DownloadWorker` executes an independent HTTP `GET` request with a `Range: bytes=<start>-<end>` header for its assigned segment.
4. Workers write received chunks directly to their disjoint byte offsets in a shared `FileChannel` using positional `FileChannel.write(ByteBuffer, position)`—avoiding shared file-cursor races and eliminating the need to merge separate temporary files at the end.
5. Swing UI updates are decoupled via a 250 ms Swing `Timer` and coalesced `SwingUtilities.invokeLater` notifications so background transfers never block the Event Dispatch Thread.

---

## 7. How File Splitting Works

`DownloadSplitter.split(totalSize, requestedThreads, rangeSupported)`:
- When `rangeSupported` is `true` and `totalSize > 0`:
  - Clamps segment count to `min(requestedThreads, totalSize)` so tiny files never produce empty segments.
  - Assigns `baseSize = totalSize / segmentCount` bytes per segment and distributes `remainder = totalSize % segmentCount` extra bytes one-by-one to the first segments.
  - Guarantees contiguous, non-overlapping inclusive ranges `[startByte, endByte]` covering `[0, totalSize - 1]`.
- When `rangeSupported` is `false` or `totalSize <= 0`:
  - Creates a single segment covering the full stream safely.

---

## 8. How Pause and Resume Work

- **Pause**: Calling `pauseDownload` sets a pause flag on the `DownloadTask`, closes active worker `InputStream`s immediately to unblock socket reads, shuts down the task's worker pool, marks unfinished segments as `PAUSED` (preserving `COMPLETED` segments), flushes the `.part` file, and persists the state to JSON.
- **Resume**: Calling `resumeDownload` probes the remote URL via `HttpDownloadClient.validateForResume` to compare `ETag`, `Last-Modified`, and `Content-Length`.
  - If compatible and range-supported, workers are launched **only** for incomplete segments, requesting `Range: bytes=(startByte + downloadedBytes)-endByte`. Already completed segments are skipped.
  - If the remote resource changed (or the server does not support ranges), the stale `.part` file is discarded and the download restarts cleanly rather than appending mismatched bytes.

---

## 9. How Download Persistence Works

- Application data is stored under `%LOCALAPPDATA%\MultithreadedDownloadManager` on Windows (or `~/.multithreaded-download-manager` elsewhere):
  - `downloads.json` (plus `downloads.json.bak`): Download metadata, URLs, paths, statuses, `ETag`, `Last-Modified`, SHA-256 checksum, and all `DownloadSegment` offsets, downloaded byte counts, and retry counts.
  - `settings.json`: User configuration.
  - `logs/downloader-*.log`: Rotating diagnostic logs.
- State is persisted on key lifecycle events (added, started, paused, resumed, segment completed, periodic 1.5s checkpoints, completed, failed, cancelled, and shutdown) via write-to-`.tmp` followed by atomic move.
- On startup, `DownloadManager.initialize()` restores saved downloads, converts any downloads interrupted mid-transfer (`Downloading`, `Connecting`, `Retrying`, `Verifying`, `Queued`) to `Paused`, and optionally auto-resumes them if enabled in Settings.

---

## 10. How to Build the Application

Prerequisites:
- **Java 17+** (JDK 17 or newer installed and `JAVA_HOME` configured)
- **Apache Maven 3.8+**

Build and package the executable JAR:

```bash
mvn clean package
```

This compiles the project, runs all JUnit 5 tests, and produces:
- `target/multithreaded-download-manager-1.0.0.jar` (shaded executable JAR with all dependencies)

---

## 11. How to Run the Application

Run the packaged executable JAR:

```bash
java -jar target/multithreaded-download-manager-1.0.0.jar
```

Or run directly via Maven:

```bash
mvn exec:java -Dexec.mainClass="com.downloader.Main"
```

---

## 12. How to Execute Tests

Run the full automated JUnit 5 test suite (uses an embedded local `HttpServer` with no internet dependency):

```bash
mvn clean test
```

---

## 13. Known Limitations

- **Checksum Verification Scope**: Standard HTTP servers rarely supply an expected cryptographic hash in response headers; therefore `FileVerifier` verifies exact segment completeness, exact byte size against `Content-Length`, and computes/displays the SHA-256 digest of the downloaded file (comparing against an expected hash only when one is explicitly provided).
- **Non-Range Servers on Pause/Resume**: Servers that do not support HTTP byte ranges (`Accept-Ranges` / `206 Partial Content`) cannot resume mid-file after pausing; resuming those downloads restarts safely from byte 0.
- **Protocol Support**: Supports HTTP and HTTPS URLs; FTP, BitTorrent, and magnet links are outside scope.
- **Dynamic Authentication**: Standard public or URL-embedded HTTP/HTTPS resources work directly; interactive login walls or OAuth browser flows are not supported.
