#!/usr/bin/env python3
"""Verify the single-App plugin composition both before and after Android packaging."""
import json
import sys
import tomllib
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
A = "{http://schemas.android.com/apk/res/android}"
features = tomllib.loads((ROOT/"config/features.toml").read_text())["feature"]
expected = {f["entry_activity"] for f in features}
assert len(expected) == len(features) and features, "empty or duplicate plugin entry"
modules = {line.split("\t")[0] for line in (ROOT/"config/generated/feature-modules.tsv").read_text().splitlines() if line and not line.startswith("#")}
assert modules == {f["gradle_module"] for f in features}
for f in features:
    proj = ROOT/f["project_dir"]
    manifest = ET.parse(proj/"src/main/AndroidManifest.xml").getroot()
    activities = manifest.findall("application/activity")
    entry = next(a for a in activities if (f["standalone_package"] + a.get(A+"name") if a.get(A+"name").startswith(".") else a.get(A+"name")) == f["entry_activity"])
    assert entry.get(A+"exported") == "false", f["id"] + ": plugin entry not private"
    assert not any(c.get(A+"name")=="android.intent.category.LAUNCHER" for c in manifest.findall(".//category")), f["id"] + ": independent launcher"
    assert f.get("runtime"), f["id"] + ": runtime missing"
    assert list((proj/"src/main").rglob(f["runtime"].split(".")[-1]+".*")), f["id"] + ": missing runtime"
pin=json.loads((ROOT/"suite/ycommon.lock.json").read_text())
assert pin["repository"]=="yagay/YCommon" and len(pin["commit"])==40
source=(ROOT/"suite/YSuite/src/main/java/com/yagay/YSuite/MainActivity.kt").read_text()
assert "StandaloneAppManager" not in source and "feature.createIntent" in source
assert "SuitePluginPermissionDialog" in source
assert "generatedFeatureModules.forEach" in (ROOT/"suite/YSuite/build.gradle.kts").read_text()
print(f"Single YSuite composition: {len(features)} private plugin entries, all in generated build catalog")
if len(sys.argv)>1:
    manifest=ET.parse(sys.argv[1]).getroot()
    assert manifest.get("package")=="com.yagay.YSuite"
    app=manifest.find("application")
    def qualified(name):
        return ("com.yagay.YSuite"+name) if name.startswith(".") else name
    names={qualified(a.get(A+"name")):a for a in app.findall("activity")}
    assert expected <= names.keys(), "missing merged plugin entries: "+str(expected-names.keys())
    for name in expected:
        assert names[name].get(A+"exported")=="false", name+" exported"
    launchers=[]
    for node in list(app.findall("activity"))+list(app.findall("activity-alias")):
        if any(c.get(A+"name")=="android.intent.category.LAUNCHER" for c in node.findall(".//category")):
            launchers.append(qualified(node.get(A+"name")))
    assert launchers==["com.yagay.YSuite.MainActivity"], launchers
    with zipfile.ZipFile(sys.argv[2]) as apk:
        assert apk.read("META-INF/xposed/java_init.list").decode().strip()=="com.yagay.YSuite.xposed.SuiteXposedModule"
        native={n.split("/")[1] for n in apk.namelist() if n.startswith("lib/") and n.endswith(".so")}
        assert native=={"arm64-v8a"}, native
    print("Merged APK: one launcher, one LSPosed entry, all plugin Activities private, ARM64 only")
