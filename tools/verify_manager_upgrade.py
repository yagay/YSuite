#!/usr/bin/env python3
"""Verify a signed manager APK is an in-place upgrade of the user's original APK."""
import argparse
from pathlib import Path
import re
import subprocess

MANAGER_ID = "com.yagay.YSuite.plugins"

def identity(apk: Path, tools: Path):
    if not apk.is_file():
        raise ValueError(f"Missing APK: {apk.name}")
    package_data = subprocess.check_output(
        [str(tools / "aapt2"), "dump", "badging", str(apk)], text=True
    )
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)'", package_data, re.M)
    if package is None or package[1] != MANAGER_ID:
        raise ValueError(f"Not the independent YSuite manager: {apk.name}")
    certificates = subprocess.check_output(
        [str(tools / "apksigner"), "verify", "--print-certs", str(apk)], text=True
    )
    digests = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([a-fA-F0-9]{64})$", certificates, re.M)
    if len(digests) != 1:
        raise ValueError(f"Expected one verified signing certificate: {apk.name}")
    debug = bool(re.search(r"^application-debuggable(?:\s|$)", package_data, re.M))
    return int(package[2]), digests[0].lower(), debug

def check(old, new):
    if new[2]:
        raise ValueError("A debuggable APK is not a production upgrade")
    if old[1] != new[1]:
        raise ValueError("Signing certificate differs from the installed manager")
    if new[0] <= old[0]:
        raise ValueError("The upgrade versionCode must exceed the installed versionCode")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path, help="Exact prior manager APK from the installed build")
    parser.add_argument("candidate", type=Path, help="Proposed production manager APK")
    parser.add_argument("build_tools", type=Path, help="Android SDK build-tools directory")
    args = parser.parse_args()
    old = identity(args.original, args.build_tools)
    new = identity(args.candidate, args.build_tools)
    check(old, new)
    print(f"Verified {MANAGER_ID}: {old[0]} → {new[0]}, same signing certificate")

if __name__ == "__main__":
    try:
        main()
    except (ValueError, subprocess.CalledProcessError) as exc:
        raise SystemExit(str(exc)) from None
