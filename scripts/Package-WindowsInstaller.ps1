param(
    [string]$JdkHome = $env:JAVA_HOME,
    [Parameter(Mandatory=$true)][string]$AppImage,
    [Parameter(Mandatory=$true)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version,
    [string]$Destination = 'target\installer',
    [switch]$ValidateOnly
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$upgradeId = '8e52ec65-11fb-43de-9b0c-49f3ea6867cb'
$projectVersion = ([xml](Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw)).project.version
if (-not $JdkHome -or -not (Test-Path -LiteralPath (Join-Path $JdkHome 'bin\jpackage.exe'))) {
    throw 'Set JAVA_HOME to a JDK containing jpackage.'
}
$image = (Resolve-Path -LiteralPath $AppImage).Path
if (-not (Test-Path -LiteralPath (Join-Path $image 'DownloadManager.exe'))) { throw 'DownloadManager app image not found.' }
if (-not (Test-Path -LiteralPath (Join-Path $image "app\multithreaded-download-manager-$projectVersion.jar"))) {
    throw 'The application JAR is missing from the image.'
}
if ($ValidateOnly) {
    Write-Output "Installer inputs valid. Version $Version, upgrade ID $upgradeId."
    return
}
if (-not (Get-Command candle.exe -ErrorAction SilentlyContinue) -or -not (Get-Command light.exe -ErrorAction SilentlyContinue)) {
    throw 'Windows MSI packaging requires WiX Toolset 3 (candle.exe and light.exe on PATH).'
}
if (-not [IO.Path]::IsPathRooted($Destination)) { $Destination = Join-Path $root $Destination }
New-Item -ItemType Directory -Force -Path $Destination | Out-Null
if (Get-ChildItem -LiteralPath $Destination -Filter '*.msi' -File) { throw 'Choose an empty installer destination.' }
& (Join-Path $JdkHome 'bin\jpackage.exe') --type msi --name DownloadManager --app-image $image `
    --app-version $Version --win-upgrade-uuid $upgradeId --win-per-user-install --win-menu --win-shortcut `
    --win-dir-chooser --dest $Destination
if ($LASTEXITCODE -ne 0) { throw "Installer packaging failed with exit code $LASTEXITCODE." }
Write-Output "Installer created in $Destination"
$msi = Get-ChildItem -LiteralPath $Destination -Filter '*.msi' -File
if ($msi.Count -ne 1) { throw 'Expected one MSI package.' }
& (Join-Path $PSScriptRoot 'Test-WindowsInstaller.ps1') -Path $msi.FullName -ExpectedVersion $Version
