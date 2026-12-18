# Multithreaded Download Manager

A Java 17 desktop download manager built with Swing, `java.net.http.HttpClient`, and Java NIO `FileChannel` for concurrent HTTP/HTTPS byte-range transfers, persistent pause/resume recovery, exponential-backoff retries, and SHA-256 verification.

![Multithreaded Download Manager Main Window](screenshots/main-window.png)

## Overview

`MultithreadedDownloadManager` accelerates large file downloads by partitioning remote resources into contiguous byte ranges and streaming them concurrently across dedicated worker threads directly to disjoint offsets in a `.part` file. Before initiating parallel transfers, the engine probes the server with HTTP `HEAD` and a verifying `Range: bytes=0-0` request to confirm genuine `206 Partial Content` support, falling back automatically to single-stream mode when range requests are unsupported or malformed.

## Key Features

- **Parallel Byte-Range Transfers:** Splits downloads across 1 to 16 configurable worker threads per task (default: 4) using HTTP `Range` headers.
- **Verified Single-Stream Fallback:** Validates HTTP `206` status and `Content-Range` headers instead of trusting `Accept-Ranges` alone, seamlessly falling back to single-stream mode on invalid server responses.
- **Positional NIO Writes:** Writes directly to disjoint offsets via `FileChannel.write(ByteBuffer, position)` on a shared `.part` file, avoiding shared file-cursor contention and eliminating post-download chunk merging.
- **True Pause and Resume Across Restarts:** Unblocks active HTTP worker streams on pause, retains completed segments, validates `ETag`, `Last-Modified`, and `Content-Length` on resume, and resumes only incomplete byte ranges.
- **Crash-Resilient JSON Persistence:** Persists download metadata, segment state, and settings via Jackson using `.tmp`-then-atomic-move writes with `.bak` recovery.
- **FIFO Queue and Concurrency Control:** Limits simultaneous active downloads (default: 3) via `DownloadQueue` without disrupting paused or cancelled items.
- **Automatic Retry with Exponential Backoff:** Retries transient network failures and HTTP `408`/`429`/`5xx` responses while preserving previously downloaded bytes.
- **Post-Download Verification:** Validates segment completeness, exact file size on disk, and computes the SHA-256 checksum before promoting `.part` files to their final destination.
- **Responsive Swing Desktop UI:** Decouples background I/O from the Event Dispatch Thread using `SwingWorker` and a 250 ms Swing `Timer` for live progress, speed, and ETA updates.

## Technology Stack

- **Language:** Java 17 (`java.net.http.HttpClient`, `java.nio.channels.FileChannel`, `java.util.concurrent.ExecutorService`, `java.util.logging`)
- **UI:** Java Swing (`JFrame`, `JTable`, `JDialog`, `SwingWorker`, `Timer`)
- **Persistence:** Jackson (`jackson-databind`, `jackson-datatype-jsr310`)
- **Build & Packaging:** Apache Maven (`maven-compiler-plugin`, `maven-surefire-plugin`, `maven-shade-plugin`)
- **Testing:** JUnit 5 (`junit-jupiter`) with an embedded `com.sun.net.httpserver.HttpServer`

## Architecture

```text
src/main/java/com/downloader/
├── Main.java                       # Application entry point, Look & Feel, shutdown hook
├── ui/
│   ├── MainFrame.java              # Main window, toolbar, JTable, renderers, footer stats
│   ├── DownloadTableModel.java     # Swing TableModel backed by Download snapshots
│   ├── AddDownloadDialog.java      # URL validation, async probe, folder & thread selector
│   └── SettingsDialog.java         # Application preferences editor
├── manager/
│   ├── DownloadManager.java        # Lifecycle, queue, persistence & UI coordinator
│   └── DownloadQueue.java          # Thread-safe FIFO queue & concurrency limiter
├── engine/
│   ├── DownloadTask.java           # Per-download orchestrator (probe, split, workers, verify)
│   ├── DownloadWorker.java         # Segment worker with stream I/O and retry loop
│   ├── DownloadSplitter.java       # Non-overlapping byte-range partitioning
│   └── HttpDownloadClient.java     # HEAD/Range probing, validation & stream opening
├── model/
│   ├── Download.java               # Thread-safe download entity & snapshot copy
│   ├── DownloadSegment.java        # Byte-range segment state & byte progress
│   ├── DownloadStatus.java         # Queued, Connecting, Downloading, Paused, Retrying, Verifying, Completed, Failed, Cancelled
│   ├── SegmentStatus.java          # PENDING, DOWNLOADING, PAUSED, COMPLETED, FAILED
│   └── DownloadSettings.java       # Default concurrency, thread count, and directory settings
├── progress/
│   ├── ProgressTracker.java        # Cross-download byte aggregation, speed & ETA
│   └── SpeedCalculator.java        # Rolling time-window throughput meter
├── persistence/
│   ├── DownloadStateManager.java   # Atomic JSON persistence & .bak fallback recovery
│   └── SettingsManager.java        # User settings JSON persistence
├── retry/
│   └── RetryHandler.java           # Transient error classification & exponential backoff
├── verification/
│   └── FileVerifier.java           # Segment, byte-size & SHA-256 verification
└── util/
    ├── AppLogger.java              # Console and rotating file logger
    ├── AppPaths.java               # OS-specific app data, logs & download paths
    ├── FileNameUtils.java          # Content-Disposition/URL parsing & collision handling
    ├── SizeFormatter.java          # Byte and transfer-rate formatting
    └── TimeFormatter.java          # ETA formatting
```

### How `ExecutorService` and `FileChannel` Work Together

1. **Task-Level Concurrency (`DownloadQueue`):** An `ExecutorService` executes up to `maxSimultaneousDownloads` active `DownloadTask` instances concurrently from a FIFO queue.
2. **Segment-Level Parallelism (`DownloadTask` & `DownloadWorker`):** Each `DownloadTask` creates a dedicated worker `ExecutorService` sized to its incomplete byte-range segments (1–16 threads). Each `DownloadWorker` opens an HTTP `GET` stream with `Range: bytes=<start>-<end>`.
3. **Lock-Free Positional Disk Writes (`FileChannel`):** Workers write buffered chunks directly at `(segment.startByte + offset)` via `FileChannel.write(ByteBuffer, position)`, which is thread-safe for disjoint file regions without sharing a mutable file pointer.
4. **Pause, Resume, and State Checkpoints:** Pausing interrupts the worker pool and closes active `InputStream`s to abort blocking socket reads, flushes the `.part` file, and atomically writes `downloads.json` (under `%LOCALAPPDATA%\MultithreadedDownloadManager` on Windows or `~/.multithreaded-download-manager` elsewhere). On resume, `HttpDownloadClient.validateForResume` compares `ETag`, `Last-Modified`, and `Content-Length` before resuming incomplete segments.

## Prerequisites

- **Java Development Kit (JDK) 17+** (`JAVA_HOME` configured)
- **Apache Maven 3.8+**

## Installation and Usage

### Build and Package

```bash
mvn clean package
```

This compiles the project, runs the automated JUnit 5 test suite, and packages a shaded executable JAR at `target/multithreaded-download-manager-1.0.0.jar`.

### Run the Application

```bash
java -jar target/multithreaded-download-manager-1.0.0.jar
```

On Windows, you can also double-click or run:

```bat
run.bat
```

## Testing

The test suite runs completely offline using an embedded `com.sun.net.httpserver.HttpServer` to simulate range requests, missing range support, malformed `Content-Range` headers, pause/resume flows, concurrency limits, retries, persistence recovery, and SHA-256 verification.

```bash
mvn clean test
```

## Known Limitations

- **Checksum Comparison:** Standard HTTP servers rarely supply an expected hash header; `FileVerifier` always verifies segment completeness, exact file size against `Content-Length`, and computes the SHA-256 digest (comparing against an expected hash when provided).
- **Non-Range Servers:** Servers that do not support `206 Partial Content` restart safely from byte `0` upon resume.
- **Protocols & Auth:** Supports HTTP and HTTPS URLs; FTP, BitTorrent, and interactive OAuth/login flows are out of scope.
