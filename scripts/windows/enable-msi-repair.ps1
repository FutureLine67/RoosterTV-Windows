param(
    [Parameter(Mandatory = $true)][string]$MsiPath
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $MsiPath)) {
    throw "MSI not found: $MsiPath"
}

$installer = New-Object -ComObject WindowsInstaller.Installer
$database = $installer.OpenDatabase($MsiPath, 1)

try {
    foreach ($propertyName in @('ARPNOMODIFY', 'ARPNOREPAIR')) {
        $delete = $database.OpenView("DELETE FROM Property WHERE Property = '$propertyName'")
        $delete.Execute()
        $delete.Close()
    }
    $database.Commit()

    $check = $database.OpenView("SELECT Property FROM Property WHERE Property = 'ARPNOMODIFY' OR Property = 'ARPNOREPAIR'")
    $check.Execute()
    $remaining = $check.Fetch()
    $check.Close()
    if ($null -ne $remaining) {
        throw 'The MSI still disables Modify or Repair.'
    }
} finally {
    $database = $null
}
Write-Output "Enabled Modify and Repair in $MsiPath"
