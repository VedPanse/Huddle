#!/usr/bin/env python3
"""Verify the opt-in Weave metrics overlay without compiling or touching radios."""

import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest


PATCH_ROOT = Path(__file__).resolve().parents[1]
SDK_ROOT = PATCH_ROOT.parent / "nearby-macos/build/swiftpm/checkouts/nearby"
METRIC_BLOCK = re.compile(
    r"^[ \t]*// HUDDLE_PACKET_METRICS_BEGIN\n.*?"
    r"^[ \t]*// HUDDLE_PACKET_METRICS_END\n",
    re.MULTILINE | re.DOTALL,
)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def git(root, *arguments):
    return subprocess.run(
        ["git", "-C", str(root), *arguments], check=True,
        capture_output=True, text=True,
    ).stdout.strip()


def apply(root, patch, *arguments):
    git(root, "apply", *arguments, str(patch))


class WeavePacketMetricsPatchTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest = json.loads((PATCH_ROOT / "metrics-manifest.json").read_text())
        cls.patch = PATCH_ROOT / cls.manifest["patch"]
        if digest(cls.patch) != cls.manifest["patch_sha256"]:
            raise AssertionError("Metrics overlay does not match its tracked SHA-256.")
        if git(SDK_ROOT, "rev-parse", "HEAD") != cls.manifest["revision"]:
            raise AssertionError("Metrics verifier requires the pinned Nearby revision.")
        temporary = tempfile.TemporaryDirectory(prefix="huddle-weave-metrics-")
        cls.addClassCleanup(temporary.cleanup)
        cls.copy = Path(temporary.name)
        states = []
        for entry in cls.manifest["files"]:
            source = SDK_ROOT / entry["path"]
            actual = digest(source)
            if actual == entry["upstream_sha256"]:
                states.append("upstream")
            elif actual in (entry["patched_sha256"], entry.get("successor_sha256")):
                states.append("patched")
            else:
                raise AssertionError("Unknown pinned metrics source: " + entry["path"])
            target = cls.copy / entry["path"]
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, target)
            if actual == entry.get("successor_sha256"):
                close = json.loads((PATCH_ROOT / "socket-close-manifest.json").read_text())
                apply(cls.copy, PATCH_ROOT / close["patch"], "--reverse", "--include=" + entry["path"])
        if len(set(states)) != 1:
            raise AssertionError("Mixed metrics source states are not silently repaired.")
        if states[0] == "patched":
            apply(cls.copy, cls.patch, "--reverse", "--check")
            apply(cls.copy, cls.patch, "--reverse")
        cls.original = {}
        for entry in cls.manifest["files"]:
            source = cls.copy / entry["path"]
            if digest(source) != entry["upstream_sha256"]:
                raise AssertionError("Metrics reverse patch did not recover pinned source.")
            cls.original[entry["path"]] = source.read_text()
        apply(cls.copy, cls.patch, "--check")
        apply(cls.copy, cls.patch)
        cls.patched = {
            entry["path"]: (cls.copy / entry["path"]).read_text()
            for entry in cls.manifest["files"]
        }

    def test_exact_hashes_and_removing_metrics_recovers_every_upstream_byte(self):
        for entry in self.manifest["files"]:
            with self.subTest(path=entry["path"]):
                self.assertEqual(entry["patched_sha256"], digest(self.copy / entry["path"]))
                source = self.patched[entry["path"]]
                self.assertGreaterEqual(len(METRIC_BLOCK.findall(source)), 2)
                self.assertEqual(self.original[entry["path"]], METRIC_BLOCK.sub("", source))

    def test_metrics_are_explicitly_opt_in_and_formats_contain_only_fixed_labels_and_sizes(self):
        for path, source in self.patched.items():
            with self.subTest(path=path):
                added = "".join(METRIC_BLOCK.findall(source))
                self.assertIn('getenv("HUDDLE_BLE_PACKET_METRICS")', added)
                self.assertIn('value != NULL && strcmp(value, "1") == 0', added)
                self.assertEqual(1, added.count("fprintf(stderr,"))
                self.assertIn("if (GNSHuddlePacketMetricsEnabled()", added)
                for unsafe in ["%@", "%p", "UUIDString", "description", "data.length", "GNCLogger"]:
                    self.assertNotIn(unsafe, added)
                formats = re.findall(r'fprintf\(stderr, ((?:"[^"\n]*"\s*)+)', added)
                self.assertEqual(1, len(formats))
                message = "".join(re.findall(r'"([^"\n]*)"', formats[0]))
                if path.endswith("GNSSocket.m"):
                    self.assertEqual(
                        r"huddle_weave role=%s phase=%s negotiated_bytes=%u current_bytes=%lu\n",
                        message,
                    )
                    self.assertIn('centralRole ? "central" : "peripheral"', added)
                    self.assertIn('firstData ? "first_data" : "current_limit_changed"', added)
                else:
                    role = "central" if path.endswith("GNSCentralPeerManager.m") else "peripheral"
                    self.assertEqual(
                        "huddle_weave role=" + role + " phase=negotiated offered_bytes=%u "
                        r"negotiated_bytes=%u current_bytes=%lu\n", message,
                    )

    def test_both_negotiation_roles_report_the_chosen_size_and_current_os_limit(self):
        central = next(source for path, source in self.patched.items() if path.endswith("GNSCentralPeerManager.m"))
        peripheral = next(source for path, source in self.patched.items() if path.endswith("GNSPeripheralServiceManager.m"))
        self.assertLess(central.index("_socket.packetSize = MIN("), central.index('"huddle_weave role=central'))
        self.assertLess(central.index('"huddle_weave role=central'), central.index("[_socket didConnect]"))
        self.assertIn("(unsigned int)packet.packetSize, (unsigned int)_socket.packetSize", central)
        self.assertIn("(unsigned long)maxWriteLength", central)
        self.assertLess(peripheral.index("socket.packetSize = MIN("), peripheral.index('"huddle_weave role=peripheral'))
        self.assertIn("(unsigned int)packet.maxPacketSize, (unsigned int)socket.packetSize", peripheral)
        self.assertIn("(unsigned long)[self socketMaximumUpdateValueLength:socket]", peripheral)

    def test_socket_reports_first_send_and_at_most_one_later_size_change(self):
        socket = next(source for path, source in self.patched.items() if path.endswith("GNSSocket.m"))
        added = "".join(METRIC_BLOCK.findall(socket))
        self.assertIn("GNSHuddlePacketMetricsEnabled() && self.isConnected", added)
        self.assertIn("maximumWriteValueLengthForType:CBCharacteristicWriteWithResponse", added)
        self.assertIn("[(CBCentral *)_peer maximumUpdateValueLength]", added)
        self.assertIn("const BOOL firstData = !_huddleMetricFirstDataSeen;", added)
        self.assertIn("_huddleMetricFirstDataSeen && !_huddleMetricLimitChangeSeen", added)
        self.assertIn("currentBytes != _huddleMetricFirstCurrentBytes", added)
        self.assertIn("if (firstData || changedLimit)", added)
        self.assertEqual(1, added.count("_huddleMetricFirstDataSeen = YES;"))
        self.assertEqual(1, added.count("_huddleMetricLimitChangeSeen = YES;"))
        self.assertIn("_huddleMetricFirstCurrentBytes = currentBytes;", added)
        self.assertNotIn("packetSize =", added)
        self.assertLess(socket.index('"huddle_weave role=%s'), socket.index("data = [data copy];"))

    def fixture(self):
        temporary = tempfile.TemporaryDirectory(prefix="huddle-metrics-preparer-")
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        checkout = root / "checkout"
        overlay = root / "overlay"
        checkout.mkdir()
        overlay.mkdir()
        for path, source in self.original.items():
            target = checkout / path
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(source)
        # The first overlay remains a separate verified input, never reset by this manifest.
        first = json.loads((PATCH_ROOT / "manifest.json").read_text())
        self.assertTrue(set(self.original).isdisjoint(entry["path"] for entry in first["files"]))
        other = checkout / first["files"][0]["path"]
        other.parent.mkdir(parents=True, exist_ok=True)
        other.write_bytes(b"Existing timeout overlay sentinel.\n")
        git(checkout, "init", "--quiet")
        git(checkout, "add", ".")
        git(checkout, "-c", "user.name=Huddle Metrics Tests", "-c",
            "user.email=huddle-metrics@example.invalid", "-c", "commit.gpgsign=false",
            "commit", "--quiet", "-m", "Pinned metrics source fixture")
        manifest = dict(self.manifest, revision=git(checkout, "rev-parse", "HEAD"))
        manifest_path = overlay / "metrics-manifest.json"
        manifest_path.write_text(json.dumps(manifest))
        shutil.copyfile(self.patch, overlay / manifest["patch"])
        spec = importlib.util.spec_from_file_location(
            "huddle_metrics_preparer", PATCH_ROOT.parent / "scripts/prepare_nearby_apple_sdk.py",
        )
        preparer = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(preparer)
        return checkout, manifest_path, manifest, preparer, other

    def snapshot(self, checkout):
        return {path: (checkout / path).read_bytes() for path in self.original}

    def test_preparer_is_idempotent_and_preserves_the_unrelated_timeout_overlay(self):
        checkout, manifest_path, _, preparer, other = self.fixture()
        previous_overlay = other.read_bytes()
        self.assertEqual("prepared", preparer.prepare(checkout, manifest_path))
        ready = self.snapshot(checkout)
        stamps = {path: (checkout / path).stat().st_mtime_ns for path in self.original}
        self.assertEqual("already prepared", preparer.prepare(checkout, manifest_path))
        self.assertEqual("already prepared", preparer.prepare(checkout, manifest_path, check_only=True))
        self.assertEqual(ready, self.snapshot(checkout))
        self.assertEqual(stamps, {path: (checkout / path).stat().st_mtime_ns for path in self.original})
        self.assertEqual(previous_overlay, other.read_bytes())

    def test_check_only_refuses_upstream_source_without_modifying_any_file(self):
        checkout, manifest_path, _, preparer, _ = self.fixture()
        before = self.snapshot(checkout)
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path, check_only=True)
        self.assertEqual(before, self.snapshot(checkout))

    def test_wrong_revision_or_patch_digest_is_rejected_before_writing(self):
        checkout, manifest_path, manifest, preparer, _ = self.fixture()
        before = self.snapshot(checkout)
        for changed in [dict(manifest, revision="0" * 40), dict(manifest, patch_sha256="0" * 64)]:
            with self.subTest(manifest=changed):
                manifest_path.write_text(json.dumps(changed))
                with self.assertRaises(preparer.PreparationError):
                    preparer.prepare(checkout, manifest_path)
                self.assertEqual(before, self.snapshot(checkout))

    def test_mixed_or_locally_edited_source_is_never_silently_repaired(self):
        checkout, manifest_path, _, preparer, _ = self.fixture()
        path = next(iter(self.original))
        target = checkout / path
        target.write_text(self.patched[path])
        mixed = self.snapshot(checkout)
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path)
        self.assertEqual(mixed, self.snapshot(checkout))
        target.write_text(target.read_text() + "\n// Unexpected local edit.\n")
        edited = self.snapshot(checkout)
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path)
        self.assertEqual(edited, self.snapshot(checkout))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk-root", type=Path, default=SDK_ROOT)
    args, unittest_args = parser.parse_known_args()
    SDK_ROOT = args.sdk_root.resolve()
    unittest.main(argv=[__file__, *unittest_args])
