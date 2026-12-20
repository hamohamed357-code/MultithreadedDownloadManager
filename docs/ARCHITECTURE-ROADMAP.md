# Download manager architecture and roadmap

This is the original planning document. See [Current architecture](CURRENT-ARCHITECTURE.md) and [Implementation status](IMPLEMENTATION-STATUS.md) for the delivered system.

## Product direction

Build a desktop download manager with three connected experiences.

1. **Direct downloads** provide IDM-style queues, segmented HTTP transfers, pause/resume, history and scheduling.
2. **Torrent downloads** accept `.torrent` files and magnet links, support file selection, show piece and peer progress, and manage seeding explicitly.
3. **Media discovery** optionally searches user-configured, authorized catalogs or provider integrations and presents playable or downloadable results. Torrentio is a useful reference for the result-selection experience. A discovery provider supplies results; a transfer engine handles a selected source.

Assumptions for this plan are Windows-first desktop delivery, Java 17 compatibility and Swing retained initially. Cross-platform support and browser integration can follow. Use only content the user has rights to access and respect provider terms. No external service is required for direct downloads.

## Current baseline

The existing application is a single Maven module. `DownloadManager` coordinates lifecycle, persistence and `DownloadQueue`, which stores concrete `DownloadTask` instances. `DownloadTask` probes HTTP, creates segments through `DownloadSplitter`, and runs a fixed pool sized to the number of incomplete segments. `DownloadWorker` writes to offsets in a `.part` file. `HttpDownloadClient` verifies range responses and resume metadata. Jackson stores state and settings, `FileVerifier` checks length and computes SHA-256, and Swing displays progress.

`DownloadSettings.MAX_THREADS` is 16, the default is 4, and the default simultaneous download count is 3. A higher cap alone increases the potential number of workers across all active downloads. The current model assumes one URL and one output file, while torrents can contain multiple files and use pieces instead of HTTP byte ranges.

## Target architecture

```text
Swing UI / optional browser intake / optional discovery UI
                 |
         Application services
   commands, queries, events, settings
                 |
     Scheduler and resource budgets
                 |
           Engine registry
         /                 \
  HTTP engine           Torrent adapter
  ranges + streams       libtorrent session
         \                 /
          Progress and lifecycle events
                 |
     Repository / checkpoints / history

Discovery providers -> normalized results -> user chooses source -> intake
```

Keep a modular monolith first. Use packages such as `application`, `domain`, `scheduler`, `engine.http`, `engine.torrent`, `discovery`, `storage` and `ui`. Introduce Maven modules only when native packaging or independent testing makes the separation worthwhile.

### Domain and contracts

Define an immutable `TransferSpec` with an ID, kind, source reference, destination, requested file selection, priority, and creation time. Use distinct source variants for HTTP, torrent file and magnet URI. Store engine-specific state separately from the common record. A `TransferSnapshot` contains status, byte counters, rates, optional ETA, current phase and an optional structured error. Torrent snapshots additionally contain selected bytes, verified bytes, peer counts and upload rate. Unknown values remain unknown.

Introduce a `TransferEngine` interface with operations equivalent to `start`, `pause`, `resume`, `cancel` and `checkpoint`, returning asynchronous completion where appropriate. Publish immutable events carrying transfer ID and run generation so late callbacks cannot update a newer run. Define idempotent commands and a single owner for state transitions. Use a registry to select engines by source kind. Keep UI code independent of engine implementations.

Common phases are queued, preparing, transferring, paused, verifying, completed, failed and cancelled. Torrent seeding is a separate post-download phase or activity, with independent stop conditions. Add waiting-for-metadata and waiting-for-peers as torrent details. A completed download remains complete when seeding stops. Record the reason for failures and whether retry is available.

### Scheduling and concurrency

Separate active transfers, HTTP connections, work items and native torrent sessions. Begin with a global budget of 24 HTTP connections, a per-host budget of 8 and a default per-download target of 4 as initial tuning values. Make budgets configurable and measure before changing defaults. The scheduler grants and releases permits around actual work, including retries, cancellation and fallback. Use fair allocation across downloads and hosts, and respect server limits and retry delays.

For a controlled increase, introduce an advanced per-download ceiling of 32 only after global and per-host limits exist. Allow 1–32 as a requested target, with the effective count bounded by permits, remaining bytes, server behavior and minimum useful range size. Report requested and effective concurrency in the UI. Start conservatively and reduce concurrency when throughput stops improving or repeated transient failures occur. Do not automatically open more connections on every download.

Decouple range count from worker count. Start with persisted fixed ranges and a bounded executor. Later allow queued unclaimed ranges to be subdivided when workers become idle, with atomic ownership and checkpoint updates. Never split a range while a worker owns it. Virtual threads would require a newer Java version and do not remove connection or disk limits.

Add separate limits for active torrent downloads and upload bandwidth. A shared torrent session owns native resources; do not create one Java thread per peer. Scheduling should account for seeding separately so completed torrents do not block queued downloads. Global bandwidth limits and user priorities belong to the scheduler, with engine-specific enforcement where supported.

### HTTP engine

Wrap the existing task as the first engine adapter. Retain the verified range probe, single-stream fallback, positional writes, retry handling and checkpoint recovery. Preserve existing saved segments when changing concurrency. If range support disappears, stop workers before restarting in single-stream mode. If remote identity changes, stop and offer a fresh download. A calculated digest is a verification result only when compared with a trusted expected digest.

Add queue priorities and bandwidth limits before sophisticated adaptive splitting. Then consider mirror selection for explicitly supplied equivalent files, with a trusted expected digest before combining data from different sources. Keep unknown-length streams single-stream. Support user-provided request context only through an explicit intake design; avoid storing credentials in ordinary history or logs.

### Torrent engine

Evaluate `jlibtorrent` as a Java binding to libtorrent. It depends on native libraries, so run a packaging spike before committing to it. Confirm supported Windows architectures, matching native and Java versions, redistribution terms and installer size. A separate local helper process is an alternative if native crashes or packaging make in-process integration impractical. The helper would own the session and communicate through a versioned local protocol.

The adapter owns session startup and shutdown, maps transfer IDs to native handles, translates alerts into snapshots, and persists native resume data alongside application state. Support `.torrent` intake and magnet metadata acquisition, file selection before downloading where metadata is available, multi-file destinations, progress based on verified pieces, pause/resume, recheck, and explicit removal with a choice about retaining files. Include seeding ratio/time limits and clear upload status. Treat unavailable peers and metadata delays as waiting states.

Use library-supported piece verification and resume handling. Checkpoint resume data on significant changes and orderly shutdown, and recover by rechecking files when resume data is absent or unusable. Test file selection and paths with multi-file fixtures. Never overwrite an existing destination silently. Avoid pretending torrent pieces are HTTP segments.

### Discovery and playback

Create a `DiscoveryProvider` interface returning normalized results with title, year, episode, quality, language, size, source kind, provider attribution and availability when known. Search is opt-in and asynchronous. Support cancellation, timeouts, deduplication and short-lived caching. Keep provider configuration separate from transfer state. Start with a local fixture provider and one authorized integration; add others only where APIs and terms permit.

Result actions depend on source kind. Direct URLs enter the HTTP engine, magnets enter the torrent engine, and supported media URLs can open in a player. For playback before a torrent finishes, treat this as a later milestone. Use the native engine's verified piece availability and a bounded local reader with seek support. Handle missing pieces and buffering explicitly. Avoid exposing partial files as if complete. A local playback integration needs platform and player compatibility testing.

### Persistence and recovery

Introduce a versioned repository interface first, retaining the JSON implementation during migration. Store common transfer records, HTTP segment checkpoints, torrent resume blobs and settings separately. Consider SQLite when history size and transactional updates justify it. Keep resume blobs separate from frequently updated progress counters. Serialize checkpoints through one writer, coalesce updates, and flush on pause and shutdown.

Provide a migration from existing JSON records to HTTP transfer records with stable IDs and paths. Back up the original data and validate migrated counts before switching the active store. On startup, mark interrupted work paused unless auto-resume is enabled. Reconcile files and checkpoint state before resuming. Handle missing files, unavailable destinations and incomplete writes with actionable status messages.

### UI and intake

Retain the main table and add filters for active, queued, paused, completed and failed transfers. Show type, progress, speed, ETA and destination. A details pane displays HTTP segments or torrent files, peers and seeding activity. Batch pause/resume and priority changes should use the same application commands as individual actions. Throttle progress rendering and dispatch all Swing mutations on the event dispatch thread.

Add a unified intake dialog for URLs, magnet links and `.torrent` files, plus clipboard detection as an opt-in convenience. Provide destination selection and collision handling. Later add browser integration via a separately installed extension and native messaging host, with explicit user selection of downloads and a fallback to normal browser downloads. Keep browser-specific code outside the engines.

## Delivery sequence

| Phase | Deliverable | Exit criteria |
| --- | --- | --- |
| 0 | Baseline and measurement | Existing tests pass; record throughput, CPU, memory and disk use for representative local HTTP fixtures. |
| 1 | Engine boundary | Existing HTTP behavior runs through the engine interface; queue no longer stores concrete `DownloadTask` objects; old JSON resumes successfully. |
| 2 | Resource scheduling | Global and per-host permits, fair queueing, configurable 32 ceiling and effective concurrency display work under cancellation and retries. |
| 3 | Torrent proof of concept | Native library loads from a packaged Windows build; a controlled local torrent fixture downloads, pauses, resumes and verifies. Document redistribution requirements. |
| 4 | Torrent product | Magnet metadata, multi-file selection, resume recovery, upload limits, seeding controls and torrent details work in the UI. |
| 5 | Discovery | Provider interface, fixture and one authorized provider return normalized results; selected results route to the appropriate engine. |
| 6 | IDM conveniences | Queue priorities, schedules, batch intake, bandwidth limits and optional browser integration have integration tests. |
| 7 | Playback and polish | If desired, verified-piece playback handles seeking and buffering; installer, upgrades and long-running recovery are validated. |
| 8 | Discovery link refresh | Expired HTTP stream links can be refreshed from the selected provider. Partial files are preserved unless the user permits restarting. |
| 9 | FTP downloads | Anonymous FTP files use a single stream with progress, verification and resume when supported by the server. |
| 10 | History workspace | Retained transfer records can be filtered, sorted and exported to CSV. |

Estimate phases after the native packaging spike and baseline measurements. Phases 1–2 can ship independently of torrent support. Keep each phase usable and avoid combining the persistence migration with the first native integration.

## Verification plan

- Preserve the existing HTTP tests and add cases for permit release, fair scheduling, changing limits, fallback and restart with prior segment state.
- Use local HTTP fixtures with varying latency and bandwidth to compare 1, 4, 8, 16 and 32 requested connections. Record effective connections, throughput and resource use. Select defaults from measurements.
- Use small, authorized local torrent fixtures with known content for single-file, multi-file, partial selection, pause/resume, missing resume data and seeding stop tests.
- Test command races such as pause during startup, cancel during verification, and late events after restart. Assert no duplicate completion or leaked resources.
- Test JSON migration, interrupted checkpoint writes, missing files, destination collisions and startup with interrupted transfers.
- Test UI command enablement and rendering with fake engines, and smoke-test the packaged application on a clean Windows machine.

## First implementation tasks

1. Add domain source types, snapshots and engine command contracts without changing user-visible behavior.
2. Adapt `DownloadTask` to the HTTP engine contract and generalize `DownloadQueue` active entries.
3. Add scheduler permits and tests before raising the settings ceiling. Update settings and add-download controls together.
4. Run a native torrent packaging spike with a local fixture and document the go/no-go decision.
5. Implement the torrent adapter and file-selection UI, then add discovery only after transfer lifecycle tests pass.

## References

- [jlibtorrent Java bindings](https://github.com/frostwire/frostwire-jlibtorrent)
- [libtorrent session reference](https://libtorrent.org/reference-Session.html)
- [libtorrent torrent handle and resume data](https://libtorrent.org/reference-Torrent_Handle.html)
- [Torrentio-style addon example](https://github.com/Treamz/torrentio-addon)

