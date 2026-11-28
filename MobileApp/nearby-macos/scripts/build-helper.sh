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
swift build --package-path "$package_dir" --scratch-path "$scratch_dir" --configuration "$configuration" -j 4
mkdir -p "$bundle_dir/Contents/MacOS"
cp "$scratch_dir/$configuration/huddle-nearby-bridge" "$bundle_dir/Contents/MacOS/huddle-nearby-bridge"
cp "$package_dir/Info.plist" "$bundle_dir/Contents/Info.plist"
/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$bundle_dir/Contents/Info.plist" >/dev/null
/usr/bin/codesign --force --sign - --options runtime "$bundle_dir"
/usr/bin/codesign --verify --strict "$bundle_dir"

# Compose copies macos/* into compose.application.resources.dir on this OS.
mkdir -p "$resources_dir"
/usr/bin/ditto "$bundle_dir" "$resources_dir/HuddleNearbyHelper.app"
echo "$bundle_dir"
