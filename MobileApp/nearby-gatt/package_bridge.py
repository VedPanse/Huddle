"""Build a self-contained Windows or Linux nearby helper on the destination OS."""

import importlib.metadata
import json
import os
import shutil
import stat
import subprocess
import sys
import sysconfig
import tempfile
import venv
from pathlib import Path

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
SECURITY = ROOT.parent / "nearby-security"
NAME = "huddle-nearby-bridge"
WINDOWS = sys.platform == "win32"
PLATFORM = "windows" if WINDOWS else "linux"
EXE = ".exe" if WINDOWS else ""


def copy_notices(target):
    target.mkdir()
    for dist in importlib.metadata.distributions():
        name = dist.metadata["Name"]
        folder = target / name
        folder.mkdir(exist_ok=True)
        for entry in dist.files or ():
            if any(part.lower().startswith(("license", "copying", "notice", "copyright"))
                   for part in entry.parts):
                source = dist.locate_file(entry)
                if source.is_file():
                    # Strip the wheel's dist-info prefix while preserving nested license paths.
                    parts = entry.parts[1:] if entry.parts[0].endswith(".dist-info") else entry.parts
                    if ".." in parts:
                        continue
                    destination = folder.joinpath(*parts)
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(source, destination)
        (folder / "METADATA").write_text(dist.read_text("METADATA") or "", encoding="utf-8")
    python_license = next((p for p in (
        Path(sysconfig.get_path("stdlib")) / "LICENSE.txt",
        Path(sys.base_prefix) / "LICENSE.txt",
        Path("/usr/share/doc") / f"libpython{sys.version_info.major}.{sys.version_info.minor}-stdlib/copyright",
    ) if p.is_file()), None)
    if python_license is None:
        raise RuntimeError("Unable to find the Python runtime license")
    shutil.copyfile(python_license, target / "Python-LICENSE.txt")
    shutil.copyfile(ROOT / "Nearby-LICENSE", target / "Nearby-LICENSE.txt")


def package():
    if sys.platform not in ("win32", "linux"):
        raise SystemExit("Build the WinRT or BlueZ helper on Windows or Linux.")
    java_home = os.environ.get("JAVA_HOME")
    maven = shutil.which("mvn.cmd" if WINDOWS else "mvn")
    if not java_home or not maven:
        raise SystemExit("Set JAVA_HOME to a full JDK and put Maven on PATH.")
    jlink = Path(java_home) / "bin" / ("jlink" + EXE)
    BUILD.mkdir(exist_ok=True)
    environment = BUILD / "packaging-venv"
    python = environment / ("Scripts/python.exe" if WINDOWS else "bin/python")
    if not python.is_file():
        venv.EnvBuilder(with_pip=True).create(environment)
    subprocess.run([python, "-m", "pip", "install", "--disable-pip-version-check",
                    "-r", ROOT / "requirements-build.txt"], check=True)
    subprocess.run([maven, "-B", "-ntp", "package"], cwd=SECURITY, check=True)
    with tempfile.TemporaryDirectory(prefix="pack-", dir=BUILD) as stage:
        stage = Path(stage)
        backend = "winrt" if WINDOWS else "dbus_fast"
        subprocess.run([
            python, "-m", "PyInstaller", "--noconfirm", "--onedir", "--noupx",
            "--name", NAME, "--distpath", stage / "dist", "--workpath", stage / "work",
            "--specpath", stage, "--collect-all", "bleak", "--collect-all", backend,
            "--collect-all", "google.protobuf", "--hidden-import", "google._upb._message",
            ROOT / "nearby_bridge.py",
        ], cwd=ROOT, check=True)
        # Compose resources are regular files. Resolve PyInstaller symlinks before staging them.
        bundle = stage / "nearby"
        shutil.copytree(stage / "dist" / NAME, bundle)
        subprocess.run([
            jlink, "--add-modules", "java.base,java.compiler,java.logging,jdk.unsupported,jdk.crypto.ec", "--strip-debug",
            "--no-header-files", "--no-man-pages", "--output", bundle / "runtime",
        ], check=True)
        shutil.copyfile(SECURITY / "target/nearby-security.jar", bundle / "nearby-security.jar")
        subprocess.run([python, __file__, "--notices", bundle / "licenses"], check=True)
        java = bundle / "runtime/bin" / ("java" + EXE)
        secure = subprocess.run(
            [java, "-jar", bundle / "nearby-security.jar", "initiator"],
            input=b"next\nclose\n", capture_output=True, check=True, timeout=20,
        )
        if not secure.stdout.startswith(b"ok ") or not secure.stdout.endswith(b"ok\n"):
            raise RuntimeError("Bundled secure peer failed its startup check")
        # EOF before a discovery command exercises the real launcher without touching the radio.
        ready = subprocess.run([
            bundle / (NAME + EXE), "--enable-radio", "--service-id",
            "com.kotlinfoundation.koko.huddle.nearby.v3", "--max-endpoint-info-bytes", "120",
            "--max-payload-bytes", "24576",
        ], input=b"", capture_output=True, check=True, timeout=20)
        if json.loads(ready.stdout.splitlines()[0]).get("type") != "ready":
            raise RuntimeError("Bundled nearby helper failed its startup check")
        # jlink's read-only notices otherwise block Gradle from updating an existing app image.
        for resource in bundle.rglob("*"):
            if resource.is_file():
                resource.chmod(resource.stat().st_mode | stat.S_IWUSR)
        output = BUILD / "app-resources" / PLATFORM / "nearby"
        output.parent.mkdir(parents=True, exist_ok=True)
        previous = stage / "previous"
        if output.exists():
            output.rename(previous)
        try:
            bundle.rename(output)
        except OSError:
            if previous.exists():
                previous.rename(output)
            raise
        print(output)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--notices":
        copy_notices(Path(sys.argv[2]))
    else:
        package()
