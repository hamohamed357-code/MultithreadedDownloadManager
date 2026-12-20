# VeloFetch

![VeloFetch logo](assets/velofetch-logo.png)

Logo files are in [assets](assets). The Windows package uses the multi-size ICO. To regenerate the PNG and ICO files after compiling, run

```powershell
java -cp target/classes scripts/Generate-VeloFetchAssets.java assets
```

A Java 17 Swing desktop download manager for direct HTTP/HTTPS downloads, BitTorrent transfers, and optional user-configured Stremio-compatible discovery.

![Light workspace](screenshots/workspace-light.png)

The desktop workspace includes an overview, download and torrent navigation, a live speed chart, contextual actions, and a saved light or dark theme. Switch themes at the bottom of the sidebar. Use Ctrl+N to add a download and Ctrl+F to search.

[Dark workspace preview](screenshots/workspace-dark.png)

## Build and run

Install JDK 17 or newer and Maven 3.8 or newer, then run

```powershell
mvn clean package
java -jar target/multithreaded-download-manager-1.0.9.jar
```

Maven selects the native torrent library for Windows x64, Linux x64, or macOS x64 when building on that platform. Windows x64 is the verified platform. Other architectures can use direct downloads, but do not have a bundled torrent runtime.

## Using the manager

- Open **History** in the sidebar to browse completed, seeding, failed and cancelled entries. Search by name, URL, category or package, filter by outcome, and sort by date, name or size. **Export CSV** saves the currently filtered and sorted entries. Source URLs and local paths are omitted from the export.

- **Add Download** also accepts anonymous FTP file URLs such as `ftp://example.org/files/archive.zip`. FTP uses one connection. Pause and resume require the server to support file size, modification time and restart. Credentials in URLs are unsupported. The shared HTTP/FTP and individual speed limits apply.

- **Add Download** accepts HTTP/HTTPS links. Choose up to 32 connections. Range support is checked before parallel transfers begin. Large transfers can use more work segments than connections, and the worker count adjusts based on measured throughput. Global and per-host limits are configurable in Settings.
- Supply an expected SHA-256 to verify a direct download. Optional mirror URLs require a trusted SHA-256 and are tried in order after a failure. Each mirror starts a fresh transfer.
- Enable **Use compatible mirrors in parallel** in Add Download to distribute ranges across mirrors with matching sizes and range support. The final SHA-256 must match. A failed mixed transfer is retried from the primary before sequential mirror fallback.
- **Import Metalink** opens a .meta4 or .metalink file for review. HTTP sources are ordered by priority. Parallel mirrors require a SHA-256 and support up to eight alternate URLs.
- Choose **More → Download speed limit** to set an individual HTTP limit. In Settings, resource profiles configure connection and bandwidth limits. A value of zero means unlimited bandwidth. Set **Keep free on disk** to reserve a minimum amount of space.
- **+ Torrent** accepts a torrent file or magnet. Select files from local metadata or leave **Choose files after magnet metadata arrives** enabled. When metadata is ready, select the torrent and use **Choose files**. Disabling this option downloads all files. Discovery can supply a file index. Torrents use a destination subfolder.
- The Windows setup registers `.torrent` files with VeloFetch. Opening a torrent file starts VeloFetch and loads its file-selection dialog. Windows requires the user to choose **VeloFetch → Always** in the Open with prompt to make it the default. File browsing uses the Windows Explorer-style file picker; folder browsing follows the selected app theme.
- **More → Torrent details** shows verified file progress and a live peer sample. **Recheck torrent files** verifies stopped torrents on disk. Missing pieces leave the torrent paused so it can be resumed.
- Settings include a separate active-torrent limit, total and per-torrent upload limits, and optional seeding time and ratio limits. Seeding stops when either configured limit is reached. Both limits default to zero, disabling post-download seeding.
- **Play Torrent** opens a browser player with buffering, seeking and retry feedback. Playback requests wait for verified pieces, and seeking requests the corresponding pieces. Browser codec support is required. Completed files can also be opened from their folder.
- **Discover** accepts an authorized addon manifest URL, supports title searches when the addon exposes searchable catalogs, and finds streams by movie or series video ID. For a series, choose the season and episode or enter a full video ID. Searches can be cancelled. Results show available quality, language, size, seed count and provider information. Save providers for reuse. **Open stream** opens a direct URL in the default browser. HTTP streams requiring addon-supplied proxy headers are skipped.
- **Priority / Schedule** sets priority or a local start time. Settings control simultaneous downloads, HTTP bandwidth, torrent upload limits, optional post-download seeding, and opt-in clipboard detection. Seeding is off by default.
- Removing a regular download can also delete its completed and partial files. Removing a torrent offers separate checkboxes for deleting downloaded data and deleting its local source `.torrent` file.

## Collecting and organizing downloads

Open **Collect links** in the sidebar to review a batch before queueing it. Paste links, import a UTF-8 TXT or CSV file, or generate a numbered sequence using `{n}`. You can also drop links, TXT/CSV files, Metalink files or torrent files onto the workspace.

CSV files can contain a header row with `url`, `name` and `category` columns. Only `url` is required. Review and edit names, categories, package names and destination folders in the preview. Duplicate links and existing filenames are flagged. Duplicate links are excluded unless you explicitly allow them. Existing files are preserved and a unique filename is chosen when needed.

The collector can set a priority and local start time for the whole batch. Leave the start time blank for immediate scheduling. **Bulk actions → Priority / Schedule** updates selected queued or paused entries.

Naming templates support `{original}`, `{name}`, `{ext}`, `{host}` and `{index}`. For example, `{index}-{name}.{ext}` numbers the filenames. Save frequently used options as a preset in the collector.

**Category rules** match extensions, host suffixes or both. The first matching rule can assign a category and destination. Built-in file categories apply when no custom rule matches. A custom destination rule applies to ordinary downloads using the default folder and to collected links.

Use **Packages** to expand or collapse related downloads. Select multiple rows with Ctrl or Shift, then choose **Bulk actions** to pause, resume, organize or remove entries. Organizing changes list metadata and leaves files in place. Reusing a package name adds downloads to the existing package.

The application stores download history and checkpoints in SQLite and settings in JSON under `%LOCALAPPDATA%\MultithreadedDownloadManager` on Windows. On other systems it uses `~/.multithreaded-download-manager`. Existing JSON download history is migrated with a backup. Removing a torrent from the list keeps its files.

### Expired discovery links

HTTP downloads added through **Discover** can request a fresh link from the same provider when the original becomes unavailable. Enable **Allow restarting partial downloads when a provider link expires** in Discover to permit an automatic restart from zero. Otherwise existing partial data is kept and you can select the stream again. Refresh requires one matching result and may be unavailable if the provider changes its metadata.

## Windows application image

After building the JAR, run

```powershell
.\scripts\package-windows.ps1 -JdkHome $env:JAVA_HOME
```

The image is written to `target\distribution\DownloadManager`. Use `-Destination target\another-folder` to build a separate image. The script refuses to overwrite an existing image. The image includes a Java runtime and the browser host executable.

For an MSI, install WiX Toolset 3 and make `candle.exe` and `light.exe` available on PATH. Then run

```powershell
.\scripts\Package-WindowsInstaller.ps1 -AppImage target\distribution\DownloadManager -Version 1.0.9
```

The script verifies the MSI version and upgrade code. Use a higher version for an upgrade and a fresh installer output folder. Test installation and upgrades on a disposable Windows VM before distribution. Download history remains in the user's application data folder.

## Shareable Windows setup

The ready-to-share single-file installer is [VeloFetch-Setup-1.0.9.exe](VeloFetch-Setup/VeloFetch-Setup-1.0.9.exe). It includes the app and Java runtime, uses the VeloFetch logo, and does not require recipients to have the source code, Maven, or Java installed. After installation, **Uninstall-VeloFetch.exe** is available with VeloFetch in the Start menu. Windows also lists it under **Settings → Apps → Installed apps**.

To update an existing installation, run the newer setup file directly. The Windows installer keeps the same upgrade ID across releases, so it updates VeloFetch in place without requiring a manual uninstall. Download progress, torrent resume data, history, settings, and logs are stored in the user's version-independent application data folder and are not removed by an app upgrade. Keep the same Windows user account when installing the update.

The installer registers VeloFetch as an app that can open `.torrent` files. To make it the default, choose **VeloFetch** and **Always** when Windows asks which app to use. If prompted later, right-click a `.torrent` file, choose **Open with → Choose another app**, select VeloFetch, and choose **Always**. Windows requires the user to confirm default-app choices.

To refresh the single-file package after source changes, install WiX Toolset 3 and run:

```powershell
.\scripts\Package-VeloFetchTrial.ps1 -JdkHome $env:JAVA_HOME -WixBin 'C:\Program Files (x86)\WiX Toolset v3.14\bin' -Destination '.\VeloFetch-Setup'
```

The script rebuilds the current source with Maven before packaging and replaces the setup file in the destination folder. It skips tests during packaging. Set `-MavenCommand` if Maven is not available as `mvn` on PATH.

## Browser link intake

The optional extension adds a link context-menu action to Chrome and Edge. Build the Windows image first. Then enable developer mode on the browser's extensions page, load the unpacked `browser-extension` folder, and copy its extension ID. Register the packaged host using that ID and its absolute executable path

```powershell
.\browser-extension\install-host.ps1 -ExtensionId <extension-id> -HostExecutable "D:\path\to\DownloadManager\DownloadManagerBrowserHost.exe" -Browser Both
```

Keep the image at that location. Register again if it moves or the extension ID changes. The desktop app picks up submitted links from its inbox. To remove the host registration, run `.\browser-extension\uninstall-host.ps1` and remove the extension in the browser. Registration is manual and applies to the current Windows user.

## Tests

```powershell
mvn test
mvn -Ddownload.benchmark=true -Dtest=HttpConcurrencyBenchmarkTest test
mvn -Ddownload.recovery.cycles=50 "-Dtest=RecoveryIntegrationTest#repeatedShutdownAndResumePreserveVerifiedDownload" test
```

The opt-in benchmark writes `target/http-concurrency-benchmark.csv`. It uses a local HTTP server and does not predict internet speeds. Tests cover range handling, pause/resume, scheduling, persistence, mirrors, browser messages, playback ranges, and local torrent peers.

The recovery test defaults to three shutdown and resume cycles. Increase `download.recovery.cycles` up to 100 for a longer local run.

See [Current architecture](docs/CURRENT-ARCHITECTURE.md), [Implementation status](docs/IMPLEMENTATION-STATUS.md) for verification and limitations, and [Architecture and roadmap](docs/ARCHITECTURE-ROADMAP.md) for the original plan.
