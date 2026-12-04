#!/usr/bin/env bash
# Проверка конфигурации и миграций без запуска JavaFX.
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ -z "${JAVA_HOME:-}" ]]; then
  echo "Задайте JAVA_HOME на JDK 21" >&2
  exit 2
fi

./mvnw -q compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
exec "$JAVA_HOME/bin/java" -cp "target/classes:$(cat target/classpath.txt)" de.archaeo.DbCheck "$@"
