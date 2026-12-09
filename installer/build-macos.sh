#!/usr/bin/env bash
# Сборка macOS DMG и app-image. Запускать на macOS с JDK 21.
set -euo pipefail
cd "$(dirname "$0")/.."

JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
"$JAVA_HOME/bin/java" -version
./mvnw -q clean package -DskipTests
rm -rf target/package-input/javafx installer/build/macos
mkdir -p target/package-input/javafx installer/build/macos
cp target/archaeo-*.jar target/package-input/archaeo.jar
mv target/package-input/javafx-*.jar target/package-input/javafx/ 2>/dev/null || true

COMMON=(
  --input target/package-input
  --main-jar archaeo.jar
  --main-class de.archaeo.App
  --name Archaeo
  --app-version 1.3.0
  --dest installer/build/macos
  --icon src/main/resources/images/app-icon.png
  --java-options -Dfile.encoding=UTF-8
  --java-options --module-path=\$APPDIR/javafx\ --add-modules=javafx.controls,javafx.fxml
)

"$JAVA_HOME/bin/jpackage" --type app-image "${COMMON[@]}"
if command -v hdiutil >/dev/null 2>&1; then
  "$JAVA_HOME/bin/jpackage" --type dmg "${COMMON[@]}"
fi
echo "Готово: installer/build/macos"
