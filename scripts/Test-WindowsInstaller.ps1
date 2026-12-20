param(
    [Parameter(Mandatory=$true)][string]$Path,
    [Parameter(Mandatory=$true)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$ExpectedVersion
)
$ErrorActionPreference = 'Stop'
$file = (Resolve-Path -LiteralPath $Path).Path
$installer = New-Object -ComObject WindowsInstaller.Installer
$database = $installer.OpenDatabase($file, 0)
$versionView = $database.OpenView('SELECT `Value` FROM `Property` WHERE `Property` = ''ProductVersion''')
try {
    $versionView.Execute()
    $versionRecord = $versionView.Fetch()
    if ($null -eq $versionRecord) { throw 'Missing MSI property ProductVersion.' }
    $version = $versionRecord.StringData(1).Trim()
} finally { $versionView.Close() }
$upgradeView = $database.OpenView('SELECT `Value` FROM `Property` WHERE `Property` = ''UpgradeCode''')
try {
    $upgradeView.Execute()
    $upgradeRecord = $upgradeView.Fetch()
    if ($null -eq $upgradeRecord) { throw 'Missing MSI property UpgradeCode.' }
    $upgrade = $upgradeRecord.StringData(1).Trim()
} finally { $upgradeView.Close() }
if ($version -ne $ExpectedVersion) { throw "Unexpected product version $version." }
if ($upgrade.Trim('{}').ToLowerInvariant() -ne '8e52ec65-11fb-43de-9b0c-49f3ea6867cb') {
    throw "Unexpected upgrade code $upgrade."
}
Write-Output "MSI metadata verified. Version $version, upgrade code $upgrade."
