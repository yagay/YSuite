#!/usr/bin/env python3
"""Verify the standalone manager does not embed Xposed or legacy shared runtime modules."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path
root = Path(__file__).resolve().parent.parent
host = root / "plugin-host"
rows = json.loads((host / "src/main/assets/plugins.json").read_text())
packages = {r["packageName"] for r in rows}
assert len(packages) == len(rows), "duplicate package"
for r in rows:
    assert re.fullmatch(r"[a-z][a-z0-9_.-]{0,63}", r["id"])
    assert re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+", r["packageName"])
    assert re.fullmatch(r"[A-Za-z0-9_.-]{1,100}", r["repository"])
ns = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(host / "src/main/AndroidManifest.xml").getroot()
assert {p.get(ns+"name") for p in manifest.findall("queries/package")} == packages
assert any(a.get(ns+"name") == "com.yagay.ycommon.PLUGIN_ENTRY" for a in manifest.findall("queries/intent/action"))
assert not manifest.findall("uses-permission"), "manager must not request privileged permissions"
assert not manifest.findall("application/service") and not manifest.findall("application/provider")
for line in (root / "config/generated/standalone-features.tsv").read_text().splitlines():
    if not line or line.startswith("#"): continue
    id,name,module,pkg,*_ = line.split("\t")
    assert any(r["id"] == id and r["packageName"] == pkg for r in rows), id
standalone = ET.parse(root / "standalone/host/src/main/AndroidManifest.xml").getroot()
entries = standalone.findall("application/activity")
assert any(a.get(ns+"name")=="com.yagay.ycommon.PLUGIN_ENTRY" for entry in entries for a in entry.findall("intent-filter/action"))
assert not list((host / "src/main").rglob("java_init.list"))
gradle = (host / "build.gradle.kts").read_text()
assert "project(" not in gradle and "libxposed" not in gradle
lock = json.loads((host / "ycommon.lock.json").read_text())
assert re.fullmatch("[0-9a-f]{40}",lock["commit"])
assert f'common-bom:{lock["version"]}' in gradle
print(f"Plugin-only host contracts passed: {len(rows)} catalog package variants")
