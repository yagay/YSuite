#!/usr/bin/env python3
"""Verify public manager discovery and exact Actions routing in a built standalone APK."""
import argparse
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
LEGACY = "com.yagay.ysuite.standalone."
PLUGIN = "com.yagay.ycommon."


def attr(node, key):
    return node.get(ANDROID + key)


def metadata(node):
    return {attr(item, "name"): attr(item, "value") for item in node.findall("meta-data")}


def verify_manifest(manifest, feature, branch):
    feature_id, name, _, package, *_ = feature
    assert manifest.get("package") == package, (name, "wrong package")
    app = manifest.find("application")
    assert app is not None, (name, "no application")
    meta = metadata(app)
    assert meta.get(LEGACY + "FEATURE_ID") == feature_id, (name, "wrong feature")
    assert meta.get(LEGACY + "ACTIONS_ARTIFACT") == name + "-debug-arm64-v8a", (name, "wrong artifact")
    assert meta.get(LEGACY + "ACTIONS_BRANCH") == branch, (name, "wrong branch")
    entries = []
    for entry in app.findall("activity") + app.findall("activity-alias"):
        if any(attr(action, "name") == PLUGIN + "PLUGIN_ENTRY" for action in entry.findall("intent-filter/action")):
            entries.append(entry)
    assert len(entries) == 1, (name, "ambiguous plugin entry")
    entry = entries[0]
    assert attr(entry, "name") == LEGACY + "StandaloneLauncherActivity", (name, "wrong launcher")
    assert attr(entry, "exported") == "true" and attr(entry, "enabled") != "false", (name, "inaccessible launcher")
    assert metadata(entry).get(PLUGIN + "PLUGIN_ID") == feature_id, (name, "wrong plugin ID")
    assert metadata(entry).get(PLUGIN + "PLUGIN_PROTOCOL") == "1", (name, "wrong protocol")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--feature", required=True)
    parser.add_argument("--branch", required=True)
    parser.add_argument("--apkanalyzer", type=Path, required=True)
    parser.add_argument("--apksigner", type=Path, required=True)
    args = parser.parse_args()
    catalog = Path(__file__).resolve().parents[1] / "config/generated/standalone-features.tsv"
    rows = [line.split("\t") for line in catalog.read_text().splitlines() if line and not line.startswith("#")]
    selected = [row for row in rows if row[1] == args.feature]
    assert len(selected) == 1, args.feature
    expected_file = f"{args.feature}-debug-arm64-v8a.apk"
    assert args.apk.name == expected_file, (args.apk.name, expected_file)
    xml = subprocess.check_output([str(args.apkanalyzer), "manifest", "print", str(args.apk)])
    verify_manifest(ET.fromstring(xml), selected[0], args.branch)
    subprocess.run([str(args.apksigner), "verify", str(args.apk)], check=True)
    print(f"Verified {args.feature}: package, discovery entry, branch, artifact, APK signature")


if __name__ == "__main__":
    main()
