#!/bin/bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
sdk="${1:-$here/../../nearby-macos/build/swiftpm/checkouts/nearby}"
python3 "$here/../../scripts/prepare_nearby_apple_sdk.py" --checkout "$sdk" \
  --manifest "$here/../socket-close-manifest.json" --check
sources="$sdk/internal/platform/implementation/apple/Mediums/BLE/Sockets/Source"
temporary="$(mktemp -d)"
trap 'rm -rf "$temporary"' EXIT
xcrun --sdk macosx clang -fobjc-arc -fmodules -I "$sdk" -framework Foundation -framework CoreBluetooth \
  "$here/socket_close_regression.m" "$sources/Peripheral/"*.m "$sources/Shared/"*.m \
  -o "$temporary/socket-close"
"$temporary/socket-close"
