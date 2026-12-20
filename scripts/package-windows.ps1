param([string]$JdkHome = $env:JAVA_HOME, [string]$Destination = 'target\distribution',
      [ValidatePattern('^\d+\.\d+\.\d+$')][string]$AppVersion = '',
      [ValidatePattern('^[A-Za-z][A-Za-z0-9]*$')][string]$AppName = 'DownloadManager')
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $AppVersion) { $AppVersion = ([xml](Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw)).project.version }
if (-not $JdkHome) { throw 'Set JAVA_HOME to a JDK containing jpackage.' }
$jpackage = Join-Path $JdkHome 'bin\jpackage.exe'
if (-not (Test-Path -LiteralPath $jpackage)) { throw 'jpackage was not found in the selected JDK.' }
$jar = Join-Path $root "target\multithreaded-download-manager-$AppVersion.jar"
if (-not (Test-Path -LiteralPath $jar)) { throw 'Build the shaded JAR with mvn package first.' }
$icon = Join-Path $root 'assets\velofetch.ico'
if (-not (Test-Path -LiteralPath $icon)) { throw 'The VeloFetch Windows icon was not found.' }
if (-not [IO.Path]::IsPathRooted($Destination)) { $Destination = Join-Path $root $Destination }
if (Test-Path -LiteralPath (Join-Path $destination $AppName)) { throw 'The app image already exists. Choose a clean target directory before rebuilding.' }
$stage = Join-Path $root ('target\package-stage-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $stage, $destination | Out-Null
try {
    Copy-Item -LiteralPath $jar -Destination $stage
    $launcher = Join-Path $stage 'browser-launcher.properties'
    "main-class=com.downloader.intake.BrowserNativeHost`nwin-console=false`nwin-menu=false`nwin-shortcut=false" |
        Set-Content -LiteralPath $launcher -Encoding ASCII
    $uninstallerLauncher = Join-Path $stage 'uninstaller-launcher.properties'
    "main-class=com.downloader.packaging.Uninstaller`nicon=$icon`nwin-console=false`nwin-menu=true`nwin-shortcut=false" |
        Set-Content -LiteralPath $uninstallerLauncher -Encoding ASCII
    & $jpackage --type app-image --name $AppName --app-version $AppVersion --icon $icon `
        --input $stage --main-jar (Split-Path -Leaf $jar) --main-class com.downloader.Main `
        --add-launcher "DownloadManagerBrowserHost=$launcher" `
        --add-launcher "Uninstall-VeloFetch=$uninstallerLauncher" `
        --add-modules 'java.desktop,java.net.http,java.sql,jdk.httpserver,java.logging,java.naming,java.management,jdk.crypto.ec,jdk.unsupported' `
        --dest $destination
    if ($LASTEXITCODE -ne 0) { throw "jpackage failed with exit code $LASTEXITCODE" }
} finally {
    $resolvedStage = (Resolve-Path -LiteralPath $stage).Path
    $targetRoot = (Resolve-Path -LiteralPath (Join-Path $root 'target')).Path
    $stageItem = Get-Item -LiteralPath $resolvedStage
    if ($stageItem.Parent.FullName -eq $targetRoot -and $stageItem.Name -match '^package-stage-[0-9a-f]{32}$' -and
        -not ($stageItem.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        Remove-Item -LiteralPath $resolvedStage -Recurse -Force
    }
}
Write-Output "Application image created in $destination\$AppName"
