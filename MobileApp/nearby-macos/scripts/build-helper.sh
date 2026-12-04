#!/bin/bash
set -euo pipefail

package_dir="$(cd "$(dirname "$0")/.." && pwd)"
configuration="${1:-debug}"
case "$configuration" in
  debug|release) ;;
  *) echo "Usage: $0 [debug|release]" >&2; exit 2 ;;
esac
scratch_dir="${HUDDLE_NEARBY_SWIFT_SCRATCH_PATH:-$package_dir/build/swiftpm}"
bundle_dir="$package_dir/build/HuddleNearbyHelper.app"
resources_dir="$package_dir/build/app-resources/macos/nearby"

# Four jobs keeps the native dependency build from starving the Kotlin build.
swift package --package-path "$package_dir" --scratch-path "$scratch_dir" resolve
python3 "$package_dir/../scripts/prepare_nearby_apple_sdk.py" --checkout "$scratch_dir/checkouts/nearby"
python3 "$package_dir/../scripts/prepare_nearby_apple_sdk.py" --checkout "$scratch_dir/checkouts/nearby" \
  --manifest "$package_dir/../nearby-apple-patches/metrics-manifest.json"
python3 "$package_dir/../scripts/prepare_nearby_apple_sdk.py" --checkout "$scratch_dir/checkouts/nearby" \
  --manifest "$package_dir/../nearby-apple-patches/channel-trial-manifest.json"
python3 "$package_dir/../scripts/prepare_nearby_apple_sdk.py" --checkout "$scratch_dir/checkouts/nearby" \
  --manifest "$package_dir/../nearby-apple-patches/socket-close-manifest.json"
swift build --package-path "$package_dir" --scratch-path "$scratch_dir" --configuration "$configuration" -j 4
mkdir -p "$bundle_dir/Contents/MacOS"
mkdir -p "$bundle_dir/Contents/Resources"
cp "$scratch_dir/$configuration/huddle-nearby-bridge" "$bundle_dir/Contents/MacOS/huddle-nearby-bridge"
cp "$package_dir/Info.plist" "$bundle_dir/Contents/Info.plist"
cp "$package_dir/../branding/icons/huddle-macos.icns" "$bundle_dir/Contents/Resources/Huddle.icns"
/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$bundle_dir/Contents/Info.plist" >/dev/null
/usr/bin/codesign --force --sign "${HUDDLE_MAC_SIGNING_IDENTITY:--}" --options runtime "$bundle_dir"
/usr/bin/codesign --verify --strict "$bundle_dir"

# Compose copies macos/* into compose.application.resources.dir on this OS.
mkdir -p "$resources_dir"
/usr/bin/ditto "$bundle_dir" "$resources_dir/HuddleNearbyHelper.app"
echo "$bundle_dir"
