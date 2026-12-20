# Implementation status

## Delivered

- HTTP range validation, positional writes, resume validation, retries, checksums, mirror fallback, adaptive worker counts, shared connection budgets and bandwidth limits.
- Queue priorities, scheduled starts, download history and desktop controls.
- Torrent files and magnets, file selection, shared native session, resume checkpoints, upload limits and optional timed seeding.
- Browser playback of verified torrent pieces through a loopback service supporting HTTP ranges and seeking.
- User-configured Stremio-compatible stream discovery, searchable catalogs, saved providers and short-lived stream caching.
- SQLite download persistence with migration from legacy JSON. Settings remain in JSON.
- Chrome and Edge link intake through an optional extension and a manually registered Windows native host.
- Windows application-image packaging with a bundled runtime.
- Dynamic redistribution of unwritten HTTP ranges, remembered host concurrency, optional parallel mirrors with SHA-256 verification, Metalink import, disk reservations and per-download speed limits.
- Resource profiles for balanced, high-throughput, gaming, quiet and low-bandwidth use.
- Magnet file selection after metadata arrives, torrent file and peer details, disk recheck, separate torrent scheduling and upload budgets, and ratio-based seeding limits.
- Phase 5 adds normalized discovery metadata, episode selection, cancellable searches, direct stream opening and a local fixture provider.
- Phase 6 adds batch priority and start-time controls, improved low-rate bandwidth limiting, and end-to-end queue and browser handoff tests.
- Phase 7 adds a browser player with buffering and retry feedback, shared piece requests for concurrent seeks, partial-file length checks, scheduled-queue recovery, repeated restart tests, and MSI packaging and metadata-validation scripts.
- Phase 8 adds automatic refresh of expired HTTP discovery links, with an opt-in restart for partial downloads and local integration tests.
- Phase 9 adds anonymous FTP file downloads, single-stream progress, server-supported pause/resume, shared and individual bandwidth limits, and local FTP integration tests.
- Phase 10 adds a history view with outcome filters, sorting and CSV export of visible records.

## Verification

The Windows build passed the full Maven suite, including real local peer transfers, magnet metadata, pause/resume and multi-file selection. The local HTTP benchmark is opt-in. A packaged browser host was smoke-tested with a framed message. The application image is built with jpackage.

The Phase 3 build ran 57 tests with one opt-in benchmark skipped. The added tests cover range splitting, Metalink parsing, disk reservations, a verified two-mirror transfer and recovery from mixed content.

## Limits and follow-up

- History shows retained transfer records. Removing an entry from the download list also removes it from History. CSV exports omit source URLs and local paths.

- The native torrent dependency is pinned to jlibtorrent 1.2.0.18. Linux and macOS x64 artifacts are available as Maven profiles, but their runtime behavior has not been verified. ARM torrent binaries are not included.
- Chrome and Edge installation through the browser UI has not been verified on this machine. Registration is opt-in.
- Playback depends on browser-supported codecs and an active torrent session. Missing pieces can time out. Completed files remain accessible through their folder.
- MSI packaging requires WiX Toolset 3. The scripts validate installer metadata, but a clean-machine installation and upgrade have not been verified here. Signing and distribution testing remain open.
- Local benchmarks and peer tests do not establish performance or compatibility on every internet connection or tracker.
- Authenticated FTP and SFTP remain unimplemented. FTP resume requires matching size and modification time plus server restart support. Disk reservations cannot predict the size of an unknown-length stream.
- Discovery refresh requires a unique result with matching title, quality, language and reported size. Providers may change these fields or return multiple matches. Partial data is kept by default if a link expires.
