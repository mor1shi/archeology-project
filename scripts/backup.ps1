param(
    [string]$Database = "$env:USERPROFILE\.archaeo\archaeo.db",
    [string]$Destination = "$env:USERPROFILE\.archaeo\backups"
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $Destination | Out-Null
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$target = Join-Path $Destination "archaeo-$stamp.db"
& sqlite3 $Database "VACUUM INTO '$target';"
if ($LASTEXITCODE -ne 0) { throw "VACUUM INTO failed: $LASTEXITCODE" }
Write-Output $target
