#!/usr/bin/env python3
"""Report authored runtime source consistently; never infer platform functionality from counts."""

from collections import defaultdict
from pathlib import Path
import subprocess


ROOT = Path(__file__).resolve().parents[2]
MODULES = {"shared", "designsystem", "androidApp", "desktopApp", "webApp"}


def classify(path: Path) -> tuple[str, str] | None:
    parts = path.parts
    if path.suffix == ".kt" and len(parts) > 4 and parts[1] in MODULES and parts[2] == "src":
        source_set = parts[3]
        if source_set != "main" and not source_set.endswith("Main"):
            return None
        labels = {
            "commonMain": "Common Kotlin (all targets)",
            "nonWebMain": "Intermediate Kotlin (Android/iOS/JVM)",
            "webMain": "Intermediate Kotlin (JS/Wasm browser)",
            "nonMobileMain": "Intermediate Kotlin (desktop/browser)",
            "androidMain": "Android Kotlin",
            "iosMain": "iOS Kotlin",
            "jvmMain": "JVM Kotlin",
            "jsMain": "JS-specific Kotlin",
            "wasmJsMain": "Wasm-specific Kotlin",
            "main": "Android Kotlin" if parts[1] == "androidApp" else "JVM Kotlin" if parts[1] == "desktopApp" else "Platform Kotlin",
        }
        return labels.get(source_set, f"{source_set} Kotlin"), "Kotlin"
    if path.suffix == ".swift":
        if path.as_posix().startswith("MobileApp/iosApp/iosApp/"):
            return "iOS Swift wrapper/nearby adapter", "Swift"
        if path.as_posix().startswith("MobileApp/nearby-macos/Sources/"):
            return "macOS Swift nearby adapter", "Swift"
    return None


def main() -> None:
    paths = subprocess.check_output(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z", "--", "MobileApp"],
        cwd=ROOT,
    ).decode().split("\0")
    groups = defaultdict(lambda: [0, 0])
    languages = defaultdict(int)
    for name in sorted(set(paths) - {""}):
        path = Path(name)
        category = classify(path)
        if category is None or not (ROOT / path).is_file():
            continue
        label, language = category
        lines = sum(bool(line.strip()) for line in (ROOT / path).read_text().splitlines())
        groups[label][0] += 1
        groups[label][1] += lines
        languages[language] += lines
    common = groups["Common Kotlin (all targets)"][1]
    kotlin = languages["Kotlin"]
    total = sum(languages.values())
    print("# Huddle shared-source report\n")
    print("Regenerate from the repository root: `python3 MobileApp/scripts/report_shared_code.py > SHARED_CODE_REPORT.md`.\n")
    print("Method: count nonblank lines, including comments and literal data, in authored runtime Kotlin/Swift sources. "
          "Apply the same method to every bucket. Include tracked and nonignored new source files. "
          "Exclude tests, generated/build output, dependencies/vendor checkouts, build scripts, resources and documentation. "
          "Intermediate source sets are shown separately; JS/Wasm are browser backends, not two distinct user platforms.\n")
    print("| Source bucket | Files | Nonblank lines |\n| --- | ---: | ---: |")
    for label in sorted(groups, key=lambda label: (label != "Common Kotlin (all targets)", label)):
        files, lines = groups[label]
        print(f"| {label} | {files} | {lines:,} |")
    print(f"\nUniversal `commonMain` Kotlin: **{common / kotlin:.1%} of authored runtime Kotlin** "
          f"({common:,}/{kotlin:,} nonblank lines).")
    print(f"Including the authored Swift adapters in the denominator: **{common / total:.1%}** "
          f"({common:,}/{total:,}).\n")
    print("These are reproducible source-sharing measurements, not a contest score, executable coverage, "
          "or proof that native capabilities work on a target. See [CONTEST_TODO.md](CONTEST_TODO.md) "
          "for platform implementation and physical acceptance boundaries.")


if __name__ == "__main__":
    main()
