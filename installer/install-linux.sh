#!/usr/bin/env bash
# Тихая установка portable-сборки в домашний каталог пользователя.
# Не требует root: ~/.local/opt/Archaeo, ~/.local/bin/archaeo и меню приложения.
set -euo pipefail
cd "$(dirname "$0")"

if [[ ! -d Archaeo ]]; then
  echo "Рядом со скриптом нет каталога Archaeo." >&2
  exit 2
fi

PREFIX="${PREFIX:-$HOME/.local}"
TARGET="$PREFIX/opt/Archaeo"
rm -rf "$TARGET"
mkdir -p "$TARGET" "$PREFIX/bin" "$PREFIX/share/applications"
cp -a Archaeo/. "$TARGET/"
ln -sf "$TARGET/bin/Archaeo" "$PREFIX/bin/archaeo"
cat > "$PREFIX/share/applications/archaeo.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Archaeo
Comment=Археология Германии
Exec=$TARGET/bin/Archaeo
Icon=$TARGET/lib/Archaeo.png
Terminal=false
Categories=Education;Science;
EOF
update-desktop-database "$PREFIX/share/applications" >/dev/null 2>&1 || true
echo "Установлено: $TARGET"
echo "Запуск: archaeo"
