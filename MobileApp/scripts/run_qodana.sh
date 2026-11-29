#!/usr/bin/env bash
# Community Android inspections, including Compose support; reports remain local.
set -euo pipefail
cd "$(dirname "$0")/.."

case "${1:-}" in
    '') ;;
    -h|--help)
        echo 'Usage: scripts/run_qodana.sh'
        echo 'Runs pinned Qodana Community for Android in Docker, with a zero-findings gate.'
        echo 'Requires Docker (8 GiB available), Python 3, Git and a configured Android SDK.'
        echo 'Reports: build/reports/qodana/; no cloud token, baseline or automatic fixes.'
        exit 0 ;;
    *) echo 'This gate accepts no inspection/threshold overrides.' >&2; exit 2 ;;
esac
[[ $# -le 1 ]] || exit 2
command -v docker >/dev/null || { echo 'Docker is required for the Android-capable Qodana engine.' >&2; exit 1; }
command -v python3 >/dev/null || { echo 'Python 3 is required to prepare the analysis workspace.' >&2; exit 1; }
command -v git >/dev/null || { echo 'Git is required to enumerate maintained sources.' >&2; exit 1; }
if pgrep -f '[o]rg.gradle.wrapper.GradleWrapperMain' >/dev/null; then
    echo 'Wait for the active Gradle invocation to finish before starting the Qodana import.' >&2
    exit 1
fi
docker info >/dev/null 2>&1 || { echo 'Start Docker, then rerun this gate.' >&2; exit 1; }
if [[ -n "$(docker ps -q --filter "label=com.huddle.qodana.project=$PWD")" ]]; then
    echo 'Wait for the active Qodana scan of this project to finish before starting another.' >&2
    exit 1
fi
memory_bytes=$(docker info --format '{{.MemTotal}}')
if [[ "$memory_bytes" -lt 7500000000 ]]; then
    echo 'Qodana Android/KMP import needs 8 GiB available to Docker. Configure that before rerunning.' >&2
    exit 1
fi

sdk_path=$(python3 scripts/prepare_qodana.py)
compose_plugin_dir="$PWD/build/quality-tools/jetpack-compose-263.8311.30/android-compose-ide-plugin"
image='jetbrains/qodana-jvm-android@sha256:d5025cd92ba0af142aa884c5c5daa2215acfe88ae397fe37dfe363261bf1ad88'
cache_key=$(printf '%s' "$PWD" | cksum | cut -d ' ' -f1)
mkdir -p build/reports/qodana
# The pinned Android image is amd64. Docker provides emulation on Apple Silicon.
# A fresh Linux volume supports Unix sockets and avoids stale IDE models referencing a prior snapshot.
# Docker removes this anonymous IDE volume with the container; dependency volumes are reusable.
exec env -u QODANA_TOKEN docker run --rm --platform linux/amd64 --cpus 4 \
    --label "com.huddle.qodana.project=$PWD" \
    -v "$PWD/build/qodana/project:/data/project" \
    -v "$PWD/build/reports/qodana:/data/results" \
    -v /data/cache \
    -v "huddle-qodana-$cache_key-gradle:/data/cache/gradle" \
    -v "huddle-qodana-$cache_key-konan:/root/.konan" \
    -v "$sdk_path:/opt/android-sdk:ro" \
    -v "$compose_plugin_dir:/opt/idea/plugins/android-compose-ide-plugin:ro" \
    "$image" scan --property idea.headless.enable.statistics=false \
    --property idea.required.plugins.id=androidx.compose.plugins.idea \
    --property=-Xmx2048m --property=-XX:ReservedCodeCacheSize=256m --property=-XX:ActiveProcessorCount=2 \
    --save-report --fail-threshold 0 --run-promo false
