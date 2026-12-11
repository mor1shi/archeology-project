# Сборка Windows EXE/MSI. Запускать на Windows с JDK 21 (jpackage + WiX Toolset 3.14+).
# Скрипт не запускался на Linux; это заготовка для CI/Windows-агента.
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root
if (-not $env:JAVA_HOME) { throw "Задайте JAVA_HOME на JDK 21" }

& "$env:JAVA_HOME\bin\java" -version
& .\mvnw.cmd -q clean package -DskipTests
New-Item -ItemType Directory -Force -Path target\package-input\javafx | Out-Null
Copy-Item target\archaeo-*.jar target\package-input\archaeo.jar -Force
Get-ChildItem target\package-input\javafx-*.jar | Move-Item -Destination target\package-input\javafx -Force


# Portable-версия: app-image + zip, работает без установки.
$portable = @(
  "--type", "app-image",
  "--input", "target\package-input",
  "--main-jar", "archaeo.jar",
  "--main-class", "de.archaeo.App",
  "--name", "Archaeo",
  "--app-version", "1.4.0",
  "--dest", "installer\build\portable",
  "--icon", "installer\app-icon.ico",
  "--java-options", "-Dfile.encoding=UTF-8",
  "--java-options", "--module-path=`$APPDIR\javafx --add-modules=javafx.controls,javafx.fxml"
)
& "$env:JAVA_HOME\bin\jpackage" @portable
if ($LASTEXITCODE -ne 0) { throw "jpackage (portable) failed: $LASTEXITCODE" }
Compress-Archive -Path "installer\build\portable\Archaeo" `
  -DestinationPath "installer\build\Archaeo-windows-portable.zip" -Force

$common = @(
  "--type", "exe",
  "--input", "target\package-input",
  "--main-jar", "archaeo.jar",
  "--main-class", "de.archaeo.App",
  "--name", "Archaeo",
  "--app-version", "1.4.0",
  "--icon", "installer\app-icon.ico",
  "--dest", "installer\build",
  "--win-menu",
  "--win-shortcut",
  "--win-dir-chooser",
  "--java-options", "-Dfile.encoding=UTF-8",
  "--java-options", "--module-path=`$APPDIR\javafx --add-modules=javafx.controls,javafx.fxml"
)
& "$env:JAVA_HOME\bin\jpackage" @common
if ($LASTEXITCODE -ne 0) { throw "jpackage (EXE) failed: $LASTEXITCODE" }

$msi = @($common | ForEach-Object { $_ })
$msi[1] = "msi"
& "$env:JAVA_HOME\bin\jpackage" @msi
if ($LASTEXITCODE -ne 0) { throw "jpackage (MSI) failed: $LASTEXITCODE" }
Write-Host "Готово: installer/build"
