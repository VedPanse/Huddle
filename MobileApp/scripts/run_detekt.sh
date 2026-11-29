#!/usr/bin/env bash
# Isolated CLI: do not put detekt's compiler dependencies on the app's Gradle classpath.
set -euo pipefail

huddle_mobile_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
huddle_detekt_version='2.0.0-alpha.6'
# GitHub release asset digest: https://api.github.com/repos/detekt/detekt/releases/tags/v2.0.0-alpha.6
huddle_detekt_sha256='d46ca62ea4d62769b5d5c3ba94d49fa9b80ba11c7dba74ddb6df7fcc2c19c5fd'
huddle_detekt_dir="$huddle_mobile_dir/build/tools/detekt/$huddle_detekt_version"
huddle_detekt_jar="$huddle_detekt_dir/detekt-cli.jar"
huddle_report_name='detekt'
huddle_default_rules=false

case "${1:-}" in
    '') ;;
    --defaults) huddle_default_rules=true; huddle_report_name='detekt-defaults' ;;
    -h|--help)
        echo 'Usage: scripts/run_detekt.sh [--defaults]'
        echo 'Analyze all maintained Kotlin/KTS sources with pinned detekt light analysis.'
        echo 'Default: official rules plus the documented Compose naming and 140-column policy.'
        echo '--defaults: unmodified official rules, written to separate report files.'
        echo 'Both modes return nonzero when findings exist. No baseline or autocorrection is used.'
        exit 0 ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
esac
[[ $# -le 1 ]] || { echo 'Only one option is supported.' >&2; exit 2; }

command -v java >/dev/null || { echo 'Java is required to run detekt.' >&2; exit 1; }
command -v curl >/dev/null || { echo 'curl is required to fetch the pinned detekt CLI.' >&2; exit 1; }
if command -v sha256sum >/dev/null; then
    huddle_sha256() { sha256sum "$1" | awk '{print $1}'; }
elif command -v shasum >/dev/null; then
    huddle_sha256() { shasum -a 256 "$1" | awk '{print $1}'; }
else
    echo 'sha256sum or shasum is required to verify detekt.' >&2
    exit 1
fi

mkdir -p "$huddle_detekt_dir" "$huddle_mobile_dir/build/reports/detekt"
if [[ ! -f "$huddle_detekt_jar" ]]; then
    huddle_download="$(mktemp "$huddle_detekt_dir/download.XXXXXX")"
    trap 'rm -f "$huddle_download"' EXIT
    curl --fail --location --silent --show-error \
        "https://github.com/detekt/detekt/releases/download/v$huddle_detekt_version/detekt-cli-$huddle_detekt_version-all.jar" \
        --output "$huddle_download"
    [[ "$(huddle_sha256 "$huddle_download")" == "$huddle_detekt_sha256" ]] || {
        echo 'Downloaded detekt checksum did not match the pinned release digest.' >&2
        exit 1
    }
    mv "$huddle_download" "$huddle_detekt_jar"
    trap - EXIT
fi
[[ "$(huddle_sha256 "$huddle_detekt_jar")" == "$huddle_detekt_sha256" ]] || {
    echo "Cached detekt checksum mismatch. Remove $huddle_detekt_jar and run again." >&2
    exit 1
}

cd "$huddle_mobile_dir"
set --
if [[ "$huddle_default_rules" == false ]]; then
    set -- --config "$huddle_mobile_dir/config/detekt/detekt.yml"
fi
printf 'detekt %s: light analysis (no type-resolution claim); reports: build/reports/detekt/%s.*\n' \
    "$huddle_detekt_version" "$huddle_report_name"
exec java -jar "$huddle_detekt_jar" \
    --input "$huddle_mobile_dir" \
    --base-path "$huddle_mobile_dir" \
    --excludes 'build/**,.gradle/**,.kotlin/**,.idea/**,qodana-QDJVMC-*/**,**/build/**,**/.gradle/**,**/.kotlin/**,**/generated/**,**/node_modules/**,**/.build/**,**/.swiftpm/**,**/.idea/**,**/qodana-QDJVMC-*/**' \
    --build-upon-default-config \
    "$@" \
    --analysis-mode light --language-version 2.4 --api-version 2.4 --jvm-target 17 \
    --fail-on-severity Warning \
    --report "sarif:build/reports/detekt/$huddle_report_name.sarif" \
    --report "html:build/reports/detekt/$huddle_report_name.html"
