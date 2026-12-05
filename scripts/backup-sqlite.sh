#!/usr/bin/env bash
# Резервная копия SQLite без остановки приложения: VACUUM INTO.
set -euo pipefail
DB="${1:-$HOME/.archaeo/archaeo.db}"
DEST="${2:-$HOME/.archaeo/backups}"
mkdir -p "$DEST"
STAMP="$(date +%Y%m%d-%H%M%S)"
TARGET="$DEST/archaeo-$STAMP.db"
sqlite3 "$DB" "VACUUM INTO '$TARGET';"
echo "$TARGET"
