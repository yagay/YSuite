#!/usr/bin/env python3
"""Build manifest-only APKs with Android SDK tools; do not compile feature code into a pack."""
import argparse
import json
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET
from zipfile import ZipFile

A = "{http://schemas.android.com/apk/res/android}"
ANDROID = "http://schemas.android.com/apk/res/android"
ROOT = Path(__file__).resolve().parents[1] / "plugin-host/file-capability"


def manifest(entry, text):
    if not re.fullmatch(r"com[.]yagay[.][a-z0-9]+[.]capability", entry["package"]):
        raise ValueError("Invalid capability package")
    if not re.fullmatch(r"[a-z][a-z0-9]+[.][a-z][a-z0-9]+", entry["id"]):
        raise ValueError("Invalid capability ID")
    if not re.fullmatch(r"[A-Za-z0-9 ]{1,60}", entry["label"]):
        raise ValueError("Invalid capability label")
    if not re.fullmatch(r"[A-Za-z0-9]+-capability-debug[.]apk", entry["output"]):
        raise ValueError("Invalid capability output")
    xml = ET.fromstring(text)
    xml.set("package", entry["package"])
    app = xml.find("application")
    app.set(A+"label", entry["label"])
    item = next(m for m in app.findall("meta-data") if m.get(A+"name") == "com.yagay.ysuite.CAPABILITY_ID")
    item.set(A+"value", entry["id"])
    if [node.tag for node in xml] != ["application"] or app.get(A+"hasCode") != "false":
        raise ValueError("A capability pack must be an inert manifest")
    if [node.tag for node in app] != ["meta-data", "meta-data"]:
        raise ValueError("A capability pack cannot declare components")
    ET.register_namespace("android", ANDROID)
    return ET.tostring(xml, encoding="utf-8", xml_declaration=True)


def tool(path, *args, capture=False):
    result = subprocess.run([str(path), *map(str, args)], check=True,
                            stdout=subprocess.PIPE if capture else None, text=True)
    return result.stdout or ""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for opt in ("build-tools", "android-jar", "debug-keystore", "output"):
        parser.add_argument("--"+opt, required=True, type=Path)
    args = parser.parse_args()
    if args.debug_keystore.name != "debug.keystore":
        parser.error("This script only produces explicitly labelled debug packages")
    args.output.mkdir(parents=True, exist_ok=True)
    entries = json.loads((ROOT/"packs.json").read_text())
    if any(len({entry[key] for entry in entries}) != len(entries) for key in ("id","package","output")):
        raise ValueError("Duplicate capability declaration")
    template = (ROOT/"src/main/AndroidManifest.xml").read_text()
    with TemporaryDirectory() as tmp_raw:
        tmp = Path(tmp_raw)
        for entry in entries:
            xml = tmp/"AndroidManifest.xml"
            xml.write_bytes(manifest(entry, template))
            unsigned, aligned, signed = (tmp/f for f in ("unsigned.apk","aligned.apk","signed.apk"))
            for f in (unsigned, aligned, signed):
                f.unlink(missing_ok=True)
            tool(args.build_tools / "aapt2", "link", "-I", args.android_jar, "--manifest", xml,
                 "--min-sdk-version", "31", "--target-sdk-version", "37",
                 "--version-code", "1", "--version-name", "1.0", "-o", unsigned)
            tool(args.build_tools / "zipalign", "-f", "4", unsigned, aligned)
            tool(args.build_tools / "apksigner", "sign", "--ks", args.debug_keystore,
                 "--ks-key-alias", "androiddebugkey", "--ks-pass", "pass:android", "--key-pass", "pass:android",
                 "--out", signed, aligned)
            tool(args.build_tools / "apksigner", "verify", signed)
            badging = tool(args.build_tools / "aapt2", "dump", "badging", signed, capture=True)
            if f"package: name='{entry['package']}'" not in badging or re.search(r"(?:uses-permission|launchable-activity)",badging):
                raise ValueError("Unexpected APK identity, permission or launcher")
            with ZipFile(signed) as apk:
                if any(p.endswith(".dex") or p.startswith(("lib/","META-INF/xposed/")) for p in apk.namelist()):
                    raise ValueError("Executable content in a capability APK")
            (args.output / entry["output"]).write_bytes(signed.read_bytes())


if __name__ == "__main__":
    main()
