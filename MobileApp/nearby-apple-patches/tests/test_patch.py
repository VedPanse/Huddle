#!/usr/bin/env python3
"""Verify the exact pinned overlay and its lifecycle contracts without builds or radios."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

PATCH_ROOT = Path(__file__).resolve().parents[1]
SDK_ROOT = PATCH_ROOT.parent / "nearby-macos/build/swiftpm/checkouts/nearby"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def git_apply(root, patch, *options):
    subprocess.run(
        ["git", "apply", *options, str(patch)],
        cwd=root,
        check=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
    )


def method(source, declaration):
    start = source.index(declaration)
    end = source.find("\n- (", start + len(declaration))
    return source[start:] if end == -1 else source[start:end]


class PinnedAppleGattPatchTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest = json.loads((PATCH_ROOT / "manifest.json").read_text())
        cls.patch = PATCH_ROOT / cls.manifest["patch"]
        if digest(cls.patch) != cls.manifest["patch_sha256"]:
            raise AssertionError("The tracked patch does not match its manifest digest.")
        cls.temporary = tempfile.TemporaryDirectory(prefix="huddle-gatt-overlay-")
        cls.addClassCleanup(cls.temporary.cleanup)
        cls.copy = Path(cls.temporary.name)
        states = []
        for entry in cls.manifest["files"]:
            source = SDK_ROOT / entry["path"]
            actual = digest(source)
            if actual == entry["upstream_sha256"]:
                states.append("upstream")
            elif actual == entry["patched_sha256"]:
                states.append("patched")
            else:
                raise AssertionError("Unrecognized pinned SDK source: " + entry["path"])
            destination = cls.copy / entry["path"]
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, destination)
        if len(set(states)) != 1:
            raise AssertionError("The SDK overlay is in a mixed state; refusing to repair it silently.")
        if states[0] == "patched":
            git_apply(cls.copy, cls.patch, "--reverse", "--check")
            git_apply(cls.copy, cls.patch, "--reverse")
        for entry in cls.manifest["files"]:
            if digest(cls.copy / entry["path"]) != entry["upstream_sha256"]:
                raise AssertionError("Reverse overlay did not recover exact pinned source.")
        cls.original = (cls.copy / cls.manifest["files"][0]["path"]).read_text()
        git_apply(cls.copy, cls.patch, "--check")
        git_apply(cls.copy, cls.patch)
        cls.source = (cls.copy / cls.manifest["files"][0]["path"]).read_text()
        cls.native_tests = (cls.copy / cls.manifest["files"][1]["path"]).read_text()

    def test_checkout_and_both_file_states_match_the_manifest(self):
        revision = subprocess.run(
            ["git", "-C", str(SDK_ROOT), "rev-parse", "HEAD"],
            check=True, capture_output=True, text=True,
        ).stdout.strip()
        self.assertEqual(self.manifest["revision"], revision)
        for entry in self.manifest["files"]:
            self.assertEqual(entry["patched_sha256"], digest(self.copy / entry["path"]))

    def test_gatt_deadline_no_longer_depends_on_transport_feature_flags(self):
        connect = method(self.source, "- (void)connectToGATTServerForPeripheral:")
        self.assertNotIn("GNCFeatureFlags.bleL2capEnabled", connect)
        self.assertIn("scheduleTimeoutInMap:strongSelf->_gattConnectionTimeoutBlocks", connect)
        self.assertIn("timeout:strongSelf->_peripheralConnectTimeout", connect)
        self.assertIn("[innerSelf cancelPeripheralConnectionIfUnused:remotePeripheral]", connect)
        # The production transform changes only the timer's gating and its explanation.
        before = method(self.original, "- (void)connectToGATTServerForPeripheral:")
        self.assertEqual(before.count("connectPeripheral:remotePeripheral"), connect.count("connectPeripheral:remotePeripheral"))
        self.assertNotIn("OverrideBoolFlagValue", connect)

    def test_success_failure_disconnect_and_radio_loss_invalidate_the_correct_timer(self):
        for declaration in [
            "- (void)gnc_centralManager:(id<GNCCentralManager>)central\n      didConnectPeripheral:",
            "- (void)gnc_centralManager:(id<GNCCentralManager>)central\n    didFailToConnectPeripheral:",
        ]:
            callback = method(self.source, declaration)
            self.assertIn("cancelConnectionTimeoutInMap:_gattConnectionTimeoutBlocks", callback)
        disconnect = method(self.source, "- (void)handleDisconnectionForIdentifier:")
        self.assertIn("if (!queuedGATT)", disconnect)
        self.assertIn("cancelConnectionTimeoutInMap:_gattConnectionTimeoutBlocks", disconnect)
        unavailable = method(self.source, "- (void)handleCentralManagerUnavailable")
        self.assertIn("[self cancelAllConnectionTimeouts]", unavailable)
        stop = method(self.source, "- (void)stop {")
        self.assertIn("[self cancelAllConnectionTimeouts]", stop)
        all_timeouts = method(self.source, "- (void)cancelAllConnectionTimeouts")
        self.assertIn("dispatch_block_cancel(timeoutBlock)", all_timeouts)
        self.assertIn("[_gattConnectionTimeoutBlocks removeAllObjects]", all_timeouts)

    def test_replacement_attempts_retire_old_timers_and_preserve_queued_connection_identity(self):
        connect = method(self.source, "- (void)connectToGATTServerForPeripheral:")
        cancel = connect.index("cancelConnectionTimeoutInMap:strongSelf->_gattConnectionTimeoutBlocks")
        install = connect.index("scheduleTimeoutInMap:strongSelf->_gattConnectionTimeoutBlocks")
        self.assertLess(cancel, install)
        self.assertIn("innerSelf->_queuedGATTConnectionAttempts[identifier] == strongQueuedAttempt", connect)
        self.assertIn("[innerSelf->_gattConnectionCompletionHandlers removeObjectForKey:identifier]", connect)
        self.assertIn("[innerSelf->_gattDisconnectionHandlers removeObjectForKey:identifier]", connect)

    def test_native_regressions_cover_the_disabled_flag_and_late_timer_effects(self):
        for name in [
            "testConnectToGATTServerTimeoutCancelsConnectionAndClearsHandler",
            "testConnectToGATTServerWithNilCompletionHandlerCancelsTimeoutOnConnect",
            "testDisconnectFailsPendingGATTAndL2CAPHandlersWithFallbackErrorAndClearsState",
            "testAdapterPoweredOffAndResettingClearsCancelingStateAndFailsPendingAttempts",
        ]:
            wrapper = method(self.native_tests, "- (void)" + name + " {")
            self.assertIn("@[ @NO, @YES ]", wrapper)
            self.assertIn("l2capEnabled.boolValue", wrapper)
        failed = method(self.native_tests, "- (void)testFailedGATTConnectCancelsTimeoutWithL2capEnabledAndDisabled")
        self.assertIn("XCTAssertEqual(completions, 1u)", failed)
        self.assertIn("XCTAssertEqual(central.canceledPeripherals.count, 0u)", failed)
        self.assertIn("Past timer deadline", failed)

    def preparer_fixture(self):
        temporary = tempfile.TemporaryDirectory(prefix="huddle-overlay-preparer-")
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        checkout = root / "checkout"
        overlay = root / "overlay"
        checkout.mkdir()
        overlay.mkdir()
        for entry in self.manifest["files"]:
            target = checkout / entry["path"]
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(self.copy / entry["path"], target)
        git_apply(checkout, self.patch, "--reverse")
        subprocess.run(["git", "init", "--quiet", str(checkout)], check=True, capture_output=True)
        subprocess.run(["git", "-C", str(checkout), "add", "."], check=True, capture_output=True)
        subprocess.run(
            ["git", "-C", str(checkout), "-c", "user.name=Huddle Overlay Tests",
             "-c", "user.email=huddle-overlay@example.invalid", "-c", "commit.gpgsign=false",
             "commit", "--quiet", "-m", "Pinned overlay source fixture"],
            check=True, capture_output=True,
        )
        revision = subprocess.run(
            ["git", "-C", str(checkout), "rev-parse", "HEAD"], check=True, capture_output=True, text=True,
        ).stdout.strip()
        manifest = dict(self.manifest, revision=revision)
        manifest_path = overlay / "manifest.json"
        manifest_path.write_text(json.dumps(manifest))
        shutil.copyfile(self.patch, overlay / manifest["patch"])
        script = PATCH_ROOT.parent / "scripts/prepare_nearby_apple_sdk.py"
        spec = importlib.util.spec_from_file_location("huddle_overlay_preparer", script)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return checkout, manifest_path, manifest, module

    def snapshot(self, checkout):
        return {entry["path"]: (checkout / entry["path"]).read_bytes() for entry in self.manifest["files"]}

    def test_preparer_is_idempotent_and_check_only_accepts_the_exact_prepared_tree(self):
        checkout, manifest_path, manifest, preparer = self.preparer_fixture()
        self.assertEqual("prepared", preparer.prepare(checkout, manifest_path))
        prepared = self.snapshot(checkout)
        stamps = {entry["path"]: (checkout / entry["path"]).stat().st_mtime_ns for entry in manifest["files"]}
        self.assertEqual("already prepared", preparer.prepare(checkout, manifest_path))
        self.assertEqual("already prepared", preparer.prepare(checkout, manifest_path, check_only=True))
        self.assertEqual(prepared, self.snapshot(checkout))
        for entry in manifest["files"]:
            target = checkout / entry["path"]
            self.assertEqual(entry["patched_sha256"], digest(target))
            self.assertEqual(stamps[entry["path"]], target.stat().st_mtime_ns)

    def test_check_only_requires_preparation_without_changing_upstream_files(self):
        checkout, manifest_path, _, preparer = self.preparer_fixture()
        before = self.snapshot(checkout)
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path, check_only=True)
        self.assertEqual(before, self.snapshot(checkout))

    def test_revision_and_patch_digest_mismatch_are_rejected_before_any_write(self):
        checkout, manifest_path, manifest, preparer = self.preparer_fixture()
        before = self.snapshot(checkout)
        wrong_revision = dict(manifest, revision="0" * 40)
        manifest_path.write_text(json.dumps(wrong_revision))
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path)
        self.assertEqual(before, self.snapshot(checkout))
        wrong_digest = dict(manifest, patch_sha256="0" * 64)
        manifest_path.write_text(json.dumps(wrong_digest))
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path)
        self.assertEqual(before, self.snapshot(checkout))

    def test_partial_or_unrecognized_overlay_is_never_repaired_silently(self):
        checkout, manifest_path, manifest, preparer = self.preparer_fixture()
        first = manifest["files"][0]["path"]
        shutil.copyfile(self.copy / first, checkout / first)
        mixed = self.snapshot(checkout)
        with self.assertRaises(preparer.PreparationError):
            preparer.prepare(checkout, manifest_path)
        self.assertEqual(mixed, self.snapshot(checkout))
        (checkout / first).write_text((checkout / first).read_text() + "\n// Unexpected local edit.\n")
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
