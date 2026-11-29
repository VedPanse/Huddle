#!/usr/bin/env python3
"""Copy maintained sources for Linux analysis without host SDK paths or local secrets."""

import os
from pathlib import Path
import re
import shutil
import subprocess
import hashlib
import urllib.request
import zipfile


def android_sdk(project: Path) -> Path:
    configured = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not configured:
        properties = project / "local.properties"
        text = properties.read_text() if properties.is_file() else ""
        match = re.search(r"^\s*sdk\.dir\s*=\s*(.+)$", text, re.MULTILINE)
        if match:
            configured = match.group(1).replace("\\ ", " ").replace("\\:", ":").replace("\\\\", "\\")
    sdk = Path(configured).expanduser().resolve() if configured else None
    if sdk is None or not (sdk / "platforms").is_dir():
        raise SystemExit("Configure the Android SDK in local.properties or ANDROID_HOME before running Qodana.")
    return sdk


def prepare(project: Path) -> None:
    snapshot = project / "build/qodana/project"
    if snapshot.exists():
        shutil.rmtree(snapshot)
    snapshot.mkdir(parents=True)
    files = subprocess.check_output(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z", "."], cwd=project
    ).decode().split("\0")
    for name in files:
        if not name:
            continue
        relative = Path(name)
        source = project / relative
        # Provider/signing configuration is not needed for analysis, even if accidentally tracked.
        if relative.name in {
            "local.properties", "google-services.json", "GoogleService-Info.plist", "keystore.properties",
            "appstore-publisher.json", "google-service-app-publisher.json",
        }:
            continue
        if relative.name.startswith(".env") or relative.suffix in {
            ".jks", ".keystore", ".p8", ".p12", ".pem", ".key", ".mobileprovision",
        }:
            continue
        if relative.suffix == ".json" and re.search(r"service[-_]?account", relative.name, flags=re.IGNORECASE):
            continue
        if not source.is_file() or source.is_symlink():
            continue
        target = snapshot / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
    (snapshot / "local.properties").write_text("sdk.dir=/opt/android-sdk\n")
    # Bound analysis-only JVM memory; the application's Gradle settings stay untouched.
    properties = snapshot / "gradle.properties"
    text = properties.read_text()
    overrides = {
        "org.gradle.jvmargs": "-Xmx1536m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8",
        "org.gradle.workers.max": "2",
        "org.gradle.daemon.idletimeout": "60000",
        "org.gradle.vfs.watch": "false",
        "org.gradle.tooling.parallel": "false",
        "kotlin.compiler.execution.strategy": "in-process",
    }
    for key, value in overrides.items():
        pattern = r"^" + re.escape(key) + r"=.*$"
        replacement = key + "=" + value
        if re.search(pattern, text, flags=re.MULTILINE):
            text = re.sub(pattern, replacement, text, flags=re.MULTILINE)
        else:
            text = text.rstrip("\n") + "\n" + replacement + "\n"
    properties.write_text(text)
    # Register actual IDE entry points; common-source preview methods also need local K2 exceptions.
    idea = snapshot / ".idea"
    idea.mkdir(exist_ok=True)
    (idea / "misc.xml").write_text('''<project version="4">
  <component name="EntryPointsManager">
    <list size="1">
      <item index="0" class="java.lang.String" itemvalue="androidx.compose.ui.tooling.preview.Preview" />
    </list>
  </component>
</project>
''')


def prepare_compose_plugin(project: Path) -> None:
    """Load the official semantic Compose naming support, without widening Kotlin naming rules."""
    version = "263.8311.30"
    digest = "93132155a297c319ec0943a971a9b59fd5e2272a2f36be61e0a48afeafaf3e11"
    tools = project / "build/quality-tools"
    tools.mkdir(parents=True, exist_ok=True)
    archive = tools / ("android-compose-ide-plugin-" + version + ".zip")
    if not archive.is_file():
        url = "https://plugins.jetbrains.com/files/18409/1224642/android-compose-ide-plugin-263.8311.30.zip"
        download = archive.with_suffix(".download")
        try:
            with urllib.request.urlopen(url) as response, download.open("wb") as output:
                shutil.copyfileobj(response, output)
            download.replace(archive)
        finally:
            download.unlink(missing_ok=True)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != digest:
        raise SystemExit("Compose inspection plugin checksum mismatch; inspect/remove the cached archive before retrying.")
    destination = tools / ("jetpack-compose-" + version)
    if destination.exists():
        shutil.rmtree(destination)
    with zipfile.ZipFile(archive) as package:
        package.extractall(destination)


if __name__ == "__main__":
    root = Path(__file__).resolve().parent.parent
    sdk = android_sdk(root)
    prepare_compose_plugin(root)
    prepare(root)
    print(sdk)
