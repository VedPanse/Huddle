#!/bin/bash
set -euo pipefail

# Local development signing only. Credentials remain in Keychain; no notarization or upload occurs.
bundle_dir="${1:?Usage: sign_macos_dev.sh APP_BUNDLE SIGNING_IDENTITY}"
identity="${2:?A Keychain signing identity is required}"

# Sign nested native code before its containing bundles. Do not enable hardened runtime on the JVM.
while IFS= read -r -d '' candidate; do
  description="$(/usr/bin/file --brief "$candidate")"
  if [[ "$description" == *Mach-O* ]]; then
    /usr/bin/codesign --force --sign "$identity" --timestamp=none --preserve-metadata=entitlements "$candidate"
  fi
done < <(/usr/bin/find "$bundle_dir/Contents" -type f \( -perm -111 -o -name '*.dylib' -o -name '*.so' \) -print0)

while IFS= read -r -d '' info; do
  container="${info%/Contents/Info.plist}"
  /usr/bin/codesign --force --sign "$identity" --timestamp=none --preserve-metadata=entitlements "$container"
done < <(/usr/bin/find "$bundle_dir" -depth -type f -path '*/Contents/Info.plist' -print0)

/usr/bin/codesign --verify --deep --strict "$bundle_dir"
