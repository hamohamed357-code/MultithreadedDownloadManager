param(
    [Parameter(Mandatory=$true)][ValidatePattern('^[a-p]{32}$')][string[]]$ExtensionId,
    [Parameter(Mandatory=$true)][string]$HostExecutable,
    [ValidateSet('Chrome','Edge','Both')][string]$Browser = 'Both'
)
$ErrorActionPreference = 'Stop'
$hostPath = (Resolve-Path -LiteralPath $HostExecutable).Path
if ([IO.Path]::GetExtension($hostPath) -ne '.exe') { throw 'Use the packaged browser host executable.' }
$folder = Join-Path $env:LOCALAPPDATA 'MultithreadedDownloadManager\browser-host'
New-Item -ItemType Directory -Force -Path $folder | Out-Null
$manifest = Join-Path $folder 'com.downloader.link_intake.json'
$json = @{
    name = 'com.downloader.link_intake'
    description = 'Download Manager link intake'
    path = $hostPath
    type = 'stdio'
    allowed_origins = @($ExtensionId | ForEach-Object { "chrome-extension://$_/" })
} | ConvertTo-Json -Depth 4
[IO.File]::WriteAllText($manifest, $json, (New-Object System.Text.UTF8Encoding($false)))
$keys = @()
if ($Browser -in @('Chrome','Both')) { $keys += 'HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.downloader.link_intake' }
if ($Browser -in @('Edge','Both')) { $keys += 'HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\com.downloader.link_intake' }
foreach ($key in $keys) {
    New-Item -Path $key -Force | Out-Null
    Set-Item -Path $key -Value $manifest
}
Write-Output "Registered Download Manager browser intake at $manifest"
