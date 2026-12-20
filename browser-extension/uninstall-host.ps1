$ErrorActionPreference = 'Stop'
foreach ($key in @('HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.downloader.link_intake',
                    'HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\com.downloader.link_intake')) {
    if (Test-Path -LiteralPath $key) { Remove-Item -LiteralPath $key }
}
Write-Output 'Browser host registration removed. The manifest remains in the application data folder.'
