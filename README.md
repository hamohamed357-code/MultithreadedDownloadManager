# VeloFetch

VeloFetch is a Java 17 desktop download manager for HTTP/HTTPS, FTP, BitTorrent, and user configured Stremio compatible discovery. It supports resumable transfers, file selection for multi file torrents, batch collection, scheduling, verification, and download organization.

## Get the Windows app

The current Windows installer is [VeloFetch-Setup-1.0.9.exe](VeloFetch-Setup/VeloFetch-Setup-1.0.9.exe). It includes a private Java runtime and installs the VeloFetch desktop app, browser host, and uninstaller.

To update an existing installation, run the newer setup while signed in as the same Windows user. Releases use the same Windows upgrade ID and keep application data in the same user data folder. Download checkpoints, torrent resume data, history, settings, and logs are stored under `%LOCALAPPDATA%\MultithreadedDownloadManager`; the installer does not need a manual uninstall for an update.

VeloFetch can open `.torrent` files. Windows may ask you to choose VeloFetch as the default app. The optional Chrome and Edge extension adds a right click action for sending links to the desktop app.

## Build from source

Requirements: JDK 17 or newer and Maven 3.8 or newer.

```powershell
mvn clean package
java -jar target/multithreaded-download-manager-1.0.9.jar
```

The Maven build selects the native torrent library for Windows x64, Linux x64, or macOS x64. Windows x64 is the packaged platform. Linux and macOS runtime behavior and non x64 architectures need additional validation.

To build a Windows app image:

```powershell
.\scripts\package-windows.ps1 -JdkHome $env:JAVA_HOME
```

To build the shareable setup, install WiX Toolset 3 and run:

```powershell
.\scripts\Package-VeloFetchTrial.ps1 `
  -JdkHome $env:JAVA_HOME `
  -WixBin 'C:\Program Files (x86)\WiX Toolset v3.14\bin' `
  -Destination '.\VeloFetch-Setup'
```

The setup script builds the current Maven project before packaging. It uses the version from `pom.xml` and the stable Windows upgrade ID. It skips tests during packaging.

## Main features

- **HTTP and HTTPS:** resumable range downloads, adaptive worker counts, global and per host connection limits, bandwidth controls, retries, and SHA-256 verification.
- **FTP:** anonymous file downloads with pause and resume when the server supports restart and reports stable file metadata. Credentials in FTP URLs are not supported.
- **Torrents:** magnet and `.torrent` intake, multi file selection, per torrent speed controls, peer and file details, recheck, optional seeding limits, and playback through verified pieces.
- **Batch collection:** paste or import links, generate numbered URL sequences, review duplicates, set categories and packages, and queue batches with priority or schedule settings.
- **Organization:** categories, category rules, packages, presets, history filtering, and CSV export.
- **Discovery:** search user configured Stremio compatible addons and open supported streams. Search can be cancelled; results depend on the configured provider.
- **Background operation:** closing the main window hides VeloFetch in the system tray. Choose **Quit VeloFetch** to pause and save active work and exit.

For detailed controls, see the sections below.

## Add and manage downloads

Use **Add Download** for HTTP, HTTPS, or anonymous FTP. Choose the destination, category, package, connections, and optional expected SHA-256. Mirror sources require a trusted expected hash. A zero bandwidth limit means unlimited.

Use **+ Torrent** with a `.torrent` file or magnet link. Choose files before downloading when metadata is available, or use **Choose files** after magnet metadata arrives. The magnet search speed depends on DHT, trackers, and reachable peers.

The **More** menu includes priority and scheduling, per download speed limits, torrent details, file selection, recheck, and playback. Removing a download can also delete its data. Torrent removal offers separate choices for downloaded data and the source `.torrent` file.

## Collect and organize

Open **Collect links** to paste links, import UTF 8 TXT or CSV, or generate a numbered sequence with `{n}`. CSV accepts `url`, `name`, and `category` columns; only `url` is required. Review names, categories, package names, and destinations before queueing.

Naming templates support `{original}`, `{name}`, `{ext}`, `{host}`, and `{index}`. Category rules can match extensions and host suffixes. Packages group related downloads and can be expanded from the sidebar.

## History and stored data

History is based on retained download entries. Removing an entry or clearing completed entries also removes it from the current History view. The current storage layer uses SQLite for transfer state and torrent resume data, with a backup migration path from the earlier JSON download file. Settings use JSON.

On Windows, data is stored in `%LOCALAPPDATA%\MultithreadedDownloadManager`. On other systems it is stored in `~/.multithreaded-download-manager`. Downloaded files remain in the destination chosen for each transfer.

## Browser link intake

The optional extension supports Chrome and Edge. Build the Windows app image, enable developer mode on the browser extensions page, load the unpacked `browser-extension` folder, and register the packaged native host with the extension ID:

```powershell
.\browser-extension\install-host.ps1 `
  -ExtensionId '<extension-id>' `
  -HostExecutable 'D:\path\to\VeloFetch\DownloadManagerBrowserHost.exe' `
  -Browser Both
```

Registration is per Windows user. Re-register if the app image moves or the extension ID changes. Use `uninstall-host.ps1` to remove the native host registration.

## Tests and benchmarks

Run the test suite with:

```powershell
mvn test
mvn -Ddownload.benchmark=true -Dtest=HttpConcurrencyBenchmarkTest test
mvn -Ddownload.recovery.cycles=50 "-Dtest=RecoveryIntegrationTest#repeatedShutdownAndResumePreserveVerifiedDownload" test
```

The benchmark uses a local HTTP server and writes `target/http-concurrency-benchmark.csv`; it does not predict internet speeds. Recovery tests default to three restart cycles. The optional cycle count can be raised to 100.

## Project notes

- [Current architecture](docs/CURRENT-ARCHITECTURE.md) describes the implemented components.
- [Implementation status](docs/IMPLEMENTATION-STATUS.md) lists current delivery boundaries and verification notes.
- [Architecture roadmap](docs/ARCHITECTURE-ROADMAP.md) is a planning document and may include work that is not implemented.
