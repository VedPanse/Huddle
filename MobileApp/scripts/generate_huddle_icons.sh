#!/usr/bin/env bash
set -euo pipefail

# Run on macOS. Creative artwork stays in one master; this only exports native icon formats.
HUDDLE_MOBILE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HUDDLE_SOURCE="${1:-$HUDDLE_MOBILE_DIR/branding/icons/huddle-orbital-source.png}"

swift "$HUDDLE_MOBILE_DIR/scripts/export_huddle_icons.swift" "$HUDDLE_SOURCE" "$HUDDLE_MOBILE_DIR"
/usr/bin/iconutil -c icns "$HUDDLE_MOBILE_DIR/branding/icons/huddle.iconset" -o "$HUDDLE_MOBILE_DIR/branding/icons/huddle-macos.icns"
mkdir -p "$HUDDLE_MOBILE_DIR/desktopApp/src/main/resources"
cp "$HUDDLE_MOBILE_DIR/branding/icons/huddle-macos.png" "$HUDDLE_MOBILE_DIR/desktopApp/src/main/resources/huddle-window-icon.png"
