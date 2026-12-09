#!/usr/bin/env bash
# Сборка переносимого app-image через jpackage.
# Требуется JDK 21 с jpackage. В Void Linux jmods могут отсутствовать,
# поэтому используется --runtime-image на существующий JDK.
set -euo pipefail
cd "$(dirname "$0")/.."

JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/openjdk21}"
if [[ ! -x "$JAVA_HOME/bin/jpackage" ]]; then
  echo "jpackage не найден в $JAVA_HOME" >&2
  exit 2
fi

JAVA_HOME="$JAVA_HOME" ./mvnw -q clean package -DskipTests
rm -rf target/package-input/javafx
mkdir -p target/package-input/javafx installer/build
cp target/archaeo-*.jar target/package-input/archaeo.jar
mv target/package-input/javafx-*.jar target/package-input/javafx/ 2>/dev/null || true

rm -rf installer/build/Archaeo
"$JAVA_HOME/bin/jpackage" \
  --type app-image \
  --input target/package-input \
  --main-jar archaeo.jar \
  --main-class de.archaeo.App \
  --name Archaeo \
  --app-version 1.3.0 \
  --icon src/main/resources/images/app-icon.png \
  --dest installer/build \
  --runtime-image "$JAVA_HOME" \
  --java-options '-Dfile.encoding=UTF-8' \
  --java-options '--module-path=$APPDIR/javafx --add-modules=javafx.controls,javafx.fxml'

cp installer/install-linux.sh installer/build/install-linux.sh
tar -C installer/build -czf installer/build/Archaeo-linux-portable.tar.gz Archaeo install-linux.sh

# DEB собирается только при наличии fakeroot; на Void Linux его обычно нет.
if command -v fakeroot >/dev/null 2>&1; then
  "$JAVA_HOME/bin/jpackage" \
    --type deb \
    --input target/package-input \
    --main-jar archaeo.jar \
    --main-class de.archaeo.App \
    --name Archaeo \
    --app-version 1.3.0 \
    --dest installer/build \
    --runtime-image "$JAVA_HOME" \
    --icon src/main/resources/images/app-icon.png \
    --linux-shortcut \
    --linux-menu-group Utility \
    --linux-deb-maintainer admin@example.org \
    --java-options '-Dfile.encoding=UTF-8' \
    --java-options '--module-path=$APPDIR/javafx --add-modules=javafx.controls,javafx.fxml'
fi

echo "Готово: installer/build/Archaeo, portable tar.gz и (при наличии fakeroot) DEB"
