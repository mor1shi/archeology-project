# Тихая portable-установка в %LOCALAPPDATA%\Programs\Archaeo без прав администратора.
param([switch]$Silent)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$zip = Join-Path $root "Archaeo-windows-portable.zip"
if (-not (Test-Path $zip)) { throw "Не найден $zip" }
$target = Join-Path $env:LOCALAPPDATA "Programs\Archaeo"
if (Test-Path $target) { Remove-Item $target -Recurse -Force }
Expand-Archive -Path $zip -DestinationPath (Split-Path $target) -Force
$exe = Join-Path $target "Archaeo.exe"
$startMenu = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs"
$shortcut = Join-Path $startMenu "Archaeo.lnk"
$shell = New-Object -ComObject WScript.Shell
$link = $shell.CreateShortcut($shortcut)
$link.TargetPath = $exe
$link.WorkingDirectory = $target
$link.Save()
Write-Host "Установлено: $target"
if (-not $Silent) { Write-Host "Запуск: $exe" }
