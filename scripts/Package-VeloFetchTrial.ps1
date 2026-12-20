param(
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$MavenCommand = 'mvn',
    [switch]$SkipSourceBuild,
    [Parameter(Mandatory=$true)][string]$WixBin,
    [string]$Destination = 'VeloFetch-Setup'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$upgradeUuid = '8e52ec65-11fb-43de-9b0c-49f3ea6867cb'
$version = ([xml](Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw)).project.version
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'The Maven project version is not a supported installer version.' }
if (-not $JdkHome) { throw 'Set JAVA_HOME to a JDK containing jpackage.' }
$jpackage = Join-Path $JdkHome 'bin\jpackage.exe'
if (-not (Test-Path -LiteralPath $jpackage)) { throw 'jpackage was not found.' }
$wix = (Resolve-Path -LiteralPath $WixBin).Path
foreach ($tool in @('candle.exe', 'light.exe')) {
    if (-not (Test-Path -LiteralPath (Join-Path $wix $tool))) { throw "Missing $tool in WiX folder." }
}
if (-not [IO.Path]::IsPathRooted($Destination)) { $Destination = Join-Path $root $Destination }
if (Test-Path -LiteralPath $Destination) {
    if (-not (Get-Item -LiteralPath $Destination).PSIsContainer) { throw 'The setup destination must be a folder.' }
    $setupName = "VeloFetch-Setup-$version.exe"
    $unexpectedFiles = @(Get-ChildItem -LiteralPath $Destination -File |
        Where-Object Name -notmatch '^VeloFetch-Setup-\d+\.\d+\.\d+\.exe$')
    $unexpectedFolders = @(Get-ChildItem -LiteralPath $Destination -Directory)
    if ($unexpectedFiles.Count -gt 0 -or $unexpectedFolders.Count -gt 0) {
        throw 'The setup destination contains other files. Choose an empty folder or remove them first.'
    }
}
if (-not $SkipSourceBuild) {
    $maven = Get-Command $MavenCommand -ErrorAction Stop
    Push-Location $root
    try {
        & $maven.Source package -DskipTests
        if ($LASTEXITCODE -ne 0) { throw "Maven source build failed with exit code $LASTEXITCODE." }
    } finally { Pop-Location }
}

$stage = Join-Path $root ('target\trial-stage-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
$previousPath = $env:PATH
try {
    & (Join-Path $PSScriptRoot 'package-windows.ps1') -JdkHome $JdkHome -Destination (Join-Path $stage 'image') -AppName VeloFetch -AppVersion $version
    if (-not $?) { throw 'Application image creation failed.' }
    $image = Join-Path $stage 'image\VeloFetch'
    $env:PATH = "$wix;$previousPath"
    $resources = Join-Path $stage 'installer-resources'
    New-Item -ItemType Directory -Path $resources | Out-Null
    $iconPath = (Resolve-Path -LiteralPath (Join-Path $root 'assets\velofetch.ico')).Path
    Copy-Item -LiteralPath $iconPath -Destination (Join-Path $resources 'VeloFetch.ico')
    $association = Join-Path $stage 'torrent-association.properties'
    @(
        'extension=torrent'
        'mime-type=application/x-bittorrent'
        "icon=$($iconPath.Replace('\','/'))"
        'description=VeloFetch Torrent File'
    ) | Set-Content -LiteralPath $association -Encoding ASCII
    $options = @('--name', 'VeloFetch', '--app-image', $image, '--app-version', $version, '--icon', (Join-Path $root 'assets\velofetch.ico'),
        '--resource-dir', $resources,
        '--file-associations', $association,
        '--win-upgrade-uuid', $upgradeUuid,
        '--win-per-user-install', '--win-menu', '--win-shortcut', '--win-dir-chooser')
    $exeDir = Join-Path $stage 'exe'
    New-Item -ItemType Directory -Path $exeDir | Out-Null
    & $jpackage --type exe @options --dest $exeDir
    if ($LASTEXITCODE -ne 0) { throw 'Setup creation failed.' }
    $exe = @(Get-ChildItem -LiteralPath $exeDir -Filter '*.exe' -File)
    if ($exe.Count -ne 1) { throw 'Expected one setup executable.' }
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    $setup = Join-Path $Destination "VeloFetch-Setup-$version.exe"
    Get-ChildItem -LiteralPath $Destination -File -Filter 'VeloFetch-Setup-*.exe' |
        Where-Object Name -ne (Split-Path -Leaf $setup) | Remove-Item -Force
    $pending = Join-Path $Destination 'VeloFetch-Setup.pending.exe'
    Copy-Item -LiteralPath $exe[0].FullName -Destination $pending
    Move-Item -LiteralPath $pending -Destination $setup -Force
    Write-Output "Trial setup created in $Destination"
} finally {
    $env:PATH = $previousPath
    $resolved = (Resolve-Path -LiteralPath $stage).Path
    $item = Get-Item -LiteralPath $resolved
    $targetRoot = (Resolve-Path -LiteralPath (Join-Path $root 'target')).Path
    if ($item.Parent.FullName -eq $targetRoot -and $item.Name -match '^trial-stage-[0-9a-f]{32}$' -and
        -not ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -and
        @(Get-ChildItem -LiteralPath $resolved -Recurse -Force -Attributes ReparsePoint).Count -eq 0) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
