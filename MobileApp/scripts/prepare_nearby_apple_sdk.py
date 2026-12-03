#!/usr/bin/env python3
"""Apply Huddle's reviewed Apple SDK overlay only to the exact pinned, known source bytes."""

import argparse
import hashlib
import json
from pathlib import Path
import subprocess


class PreparationError(RuntimeError):
    """An unexpected checkout is never overwritten or silently accepted."""


def digest(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def prepare(checkout: Path, manifest_path: Path, check_only: bool = False) -> str:
    checkout = checkout.resolve(strict=True)
    manifest_path = manifest_path.resolve(strict=True)
    manifest = json.loads(manifest_path.read_text())
    revision = subprocess.run(
        ["git", "-C", str(checkout), "rev-parse", "HEAD"], check=True, capture_output=True, text=True,
    ).stdout.strip()
    if revision != manifest["revision"]:
        raise PreparationError("Nearby revision differs from Huddle's pinned Apple SDK. No files changed.")
    patch = manifest_path.parent / manifest["patch"]
    if digest(patch) != manifest["patch_sha256"]:
        raise PreparationError("The tracked Nearby overlay digest does not match its manifest.")
    states = []
    for item in manifest["files"]:
        source = (checkout / item["path"]).resolve(strict=True)
        if not source.is_relative_to(checkout):
            raise PreparationError("A Nearby overlay path escapes its checkout.")
        actual = digest(source)
        if actual == item["patched_sha256"]:
            states.append("patched")
        elif actual == item["upstream_sha256"]:
            states.append("upstream")
        else:
            raise PreparationError(f"Unexpected Nearby source: {item['path']}. No files changed.")
    if states and all(state == "patched" for state in states):
        return "already prepared"
    if not states or any(state != "upstream" for state in states):
        raise PreparationError("Nearby has a partial overlay. No files changed; review that checkout.")
    if check_only:
        raise PreparationError("Resolve and prepare Huddle's Apple Nearby SDK before compilation.")
    command = ["git", "-C", str(checkout), "apply"]
    subprocess.run(command + ["--check", str(patch)], check=True, capture_output=True)
    subprocess.run(command + [str(patch)], check=True, capture_output=True)
    for item in manifest["files"]:
        if digest(checkout / item["path"]) != item["patched_sha256"]:
            raise PreparationError("Nearby preparation did not produce the pinned overlay bytes.")
    return "prepared"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkout", required=True, type=Path)
    parser.add_argument("--manifest", type=Path, default=Path(__file__).resolve().parents[1] / "nearby-apple-patches/manifest.json")
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    try:
        result = prepare(args.checkout, args.manifest, args.check)
    except (PreparationError, OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Huddle Nearby preparation failed: {error}\n")
    print(f"Huddle Apple Nearby SDK: {result} (pinned GATT connection cleanup; BLE transport unchanged).")


if __name__ == "__main__":
    main()
