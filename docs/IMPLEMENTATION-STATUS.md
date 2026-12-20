# Implementation status

This page describes the VeloFetch 1.0.9 source and Windows package.

## Included

- HTTP and HTTPS downloads with range validation, resume checks, retries, SHA-256 verification, optional mirrors, adaptive workers, and shared connection and bandwidth limits.
- Anonymous FTP downloads with server supported resume, shared bandwidth limits, and disk reservations.
- BitTorrent and magnet transfers with multi file selection, resume checkpoints, recheck, peer and file details, seeding limits, and browser based playback of verified pieces.
- Queue priorities and schedules, batch link collection, packages, categories, category rules, presets, Metalink import, and CSV export.
- User configured Stremio compatible discovery with searchable catalogs, cancellation, episode selection, and expired link refresh.
- SQLite transfer state with migration from the earlier JSON file, plus JSON settings and a version independent Windows data folder.
- A single running desktop instance. Reopening the app or opening an associated torrent forwards the request to the existing window. Closing the window hides it to the system tray; **Quit VeloFetch** saves and exits.
- Optional Chrome and Edge link intake through a manually registered native messaging host.
- Windows app image and single file setup packaging. Releases share a Windows upgrade ID so later setup versions can update the existing install.

## Current limitations

- History is a view over retained download entries. Removing an entry or clearing completed entries also removes it from History; a separate persistent archive is not implemented.
- Browser integration currently adds a link context menu. Automatic download interception and cookie forwarding are not implemented.
- Custom per download HTTP headers, proxy configuration, authenticated FTP/FTPS, and SFTP are not implemented.
- Torrent playback uses the browser's supported codecs. External VLC or mpv launching is not implemented.
- The tray keeps the app running when the main window closes. Desktop completion notifications and pause, exit, or sleep queue completion actions are not implemented.
- Diagnostics and a host profile management screen are not included. Host concurrency data is maintained automatically.
- Table sorting and column visibility are available; persistent per user column layouts are not implemented.
- Windows x64 is the packaged platform. Linux and macOS x64 have Maven profiles but need runtime validation; ARM torrent binaries are not included.
- Browser registration and clean machine installer upgrades need broader distribution testing. Signing is not configured.

## Verification notes

The repository includes unit and local integration tests for transfer scheduling, persistence, FTP, torrent peers, discovery, browser messages, and the workspace UI. Packaging scripts skip tests. Run `mvn test` to execute the suite. No test suite was run as part of the documentation refresh.
