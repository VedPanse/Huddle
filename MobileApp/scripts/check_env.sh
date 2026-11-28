#!/usr/bin/env bash
# Verify the local build prerequisites without reading or printing provider credentials.
set -euo pipefail
huddle_mobile_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
while [[ $# -gt 0 ]]; do
    case "$1" in
        --phase) shift; [[ "${1:-}" == "getting-started" || "${1:-}" == "all" ]] || { echo "Huddle uses the local getting-started workflow." >&2; exit 2; } ;;
        --strict) ;;
        -h|--help) echo "Usage: check_env.sh [--phase getting-started] [--strict]"; exit 0 ;;
        *) echo "Unknown option: $1" >&2; exit 2 ;;
    esac
    shift
done
command -v java >/dev/null || { echo "Java is missing." >&2; exit 1; }
huddle_sdk_dir="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -f "$huddle_mobile_dir/local.properties" ]]; then
    huddle_local_sdk="$(sed -n 's/^sdk\.dir=//p' "$huddle_mobile_dir/local.properties" | tail -n 1)"
    [[ -z "$huddle_local_sdk" ]] || huddle_sdk_dir="$huddle_local_sdk"
fi
[[ -n "$huddle_sdk_dir" && -d "$huddle_sdk_dir" ]] || { echo "Set sdk.dir in MobileApp/local.properties or ANDROID_HOME." >&2; exit 1; }
echo "Java is available; Android SDK is configured. Huddle requires no cloud keys."
