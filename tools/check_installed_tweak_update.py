#!/usr/bin/env python3
"""Read-only preflight for updating an installed TWEAK APK without losing data."""
import argparse
import re
import subprocess
import sys
import tempfile
from pathlib import Path

from apk_signer_digest import signer_digest


def run(*args):
    return subprocess.run(args, check=True, text=True, capture_output=True).stdout


def badging(text):
    match = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)'", text, re.M)
    if not match:
        raise ValueError("APK package/version unavailable")
    return match.group(1), int(match.group(2))


def minimum_sdk(text):
    """Read the APK minimum Android API level; fail closed if unavailable."""
    match = re.search(r"^sdkVersion:'([0-9]+)'[ \t\r]*$", text, re.M)
    if not match:
        raise ValueError("APK minimum Android SDK unavailable")
    return int(match.group(1))


def certificate(text):
    # Do not approve ambiguous or multi-signer APKs just because one
    # certificate digest matches the installed app.
    return signer_digest(text)


def preflight(apk, adb, aapt, apksigner):
    apk_badging = run(aapt, "dump", "badging", str(apk))
    package, new_version = badging(apk_badging)
    required_sdk = minimum_sdk(apk_badging)
    device_sdk_text = run(adb, "shell", "getprop", "ro.build.version.sdk").strip()
    if not device_sdk_text.isdecimal():
        raise ValueError("Device Android SDK unavailable")
    device_sdk = int(device_sdk_text)
    if device_sdk < required_sdk:
        raise ValueError(f"APK requires Android API {required_sdk}, device has {device_sdk}")
    if package != "com.study.tweek":
        raise ValueError("Not a standard TWEAK update: " + package)
    new_cert = certificate(run(apksigner, "verify", "--print-certs", str(apk)))
    paths = run(adb, "shell", "pm", "path", package).splitlines()
    base = [line.partition(":")[2].strip() for line in paths
            if line.startswith("package:") and line.partition(":")[2].strip().endswith("/base.apk")]
    if len(base) != 1:
        raise ValueError("Standard TWEAK is not installed, or base APK is unavailable")
    with tempfile.TemporaryDirectory(prefix="tweak-update-check-") as tmp:
        installed = Path(tmp) / "installed.apk"
        subprocess.run([adb, "pull", base[0], str(installed)],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
        old_package, old_version = badging(run(aapt, "dump", "badging", str(installed)))
        old_cert = certificate(run(apksigner, "verify", "--print-certs", str(installed)))
    if old_package != package:
        raise ValueError("Installed package does not match")
    if new_version <= old_version:
        raise ValueError(f"Update version {new_version} must exceed installed {old_version}")
    if new_cert != old_cert:
        raise ValueError("Signing certificate mismatch: uninstalling would risk app data")
    return package, old_version, new_version


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("--apksigner", default="apksigner")
    args = parser.parse_args()
    try:
        package, old, new = preflight(args.apk, args.adb, args.aapt, args.apksigner)
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        print("BLOCKED: " + str(exc), file=sys.stderr)
        return 1
    print(f"SAFE TO ATTEMPT UPDATE: {package}, version {old} -> {new}")
    print("This check does not install, uninstall, or modify app data.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
