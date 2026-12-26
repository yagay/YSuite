#!/usr/bin/env python3
"""Check source and actual merged APKs for the independent extension boundary."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
A = "{http://schemas.android.com/apk/res/android}"
PERM = "com.yagay.YSuite.permission.BIND_EXTENSION"
ACTION = "com.yagay.ysuite.extension.BIND"
META_ID = "com.yagay.ysuite.extension.ID"
META_VERSION = "com.yagay.ysuite.extension.PROTOCOL"

def check_host(root):
    declarations = [p for p in root.findall("permission") if p.get(A+"name") == PERM]
    assert len(declarations) == 1 and declarations[0].get(A+"protectionLevel") in ("signature", "0x2", "2")
    activity = next(a for a in root.findall("application/activity") if a.get(A+"name").endswith("ExtensionCenterActivity"))
    assert activity.get(A+"exported") == "false"
    assert not activity.findall("intent-filter")
    provider = next(p for p in root.findall("application/provider") if p.get(A+"name").endswith("ExtensionInstallProvider"))
    assert provider.get(A+"exported") == "false"
    assert provider.get(A+"grantUriPermissions") == "true"

def check_plugin(root, plugin_id):
    assert not root.findall("application/activity") and not root.findall("application/activity-alias")
    assert not root.findall("uses-permission"), "reference extension must not request permissions"
    services = root.findall("application/service")
    assert len(services) == 1
    service = services[0]
    assert service.get(A+"exported") == "true" and service.get(A+"permission") == PERM
    assert [a.get(A+"name") for a in service.findall("intent-filter/action")] == [ACTION]
    meta = {m.get(A+"name"): m.get(A+"value") for m in service.findall("meta-data")}
    assert meta[META_ID] == plugin_id and meta[META_VERSION] == ("2" if plugin_id == "yparam-settings" else "1")

check_host(ET.parse(ROOT/"suite/YSuite/src/main/AndroidManifest.xml").getroot())
check_plugin(ET.parse(ROOT/"extensions/diagnostics/src/main/AndroidManifest.xml").getroot(), "suite-diagnostics")
check_plugin(ET.parse(ROOT/"extensions/yparam/src/main/AndroidManifest.xml").getroot(), "yparam-settings")
assert 'implementation(project(":extension-yparam"))' not in (ROOT/"suite/YSuite/build.gradle.kts").read_text()
assert 'implementation(project(":extension-diagnostics"))' not in (ROOT/"suite/YSuite/build.gradle.kts").read_text()
assert 'project(":extension-diagnostics").projectDir' in (ROOT/"settings.gradle.kts").read_text()

if len(sys.argv) > 1:
    assert len(sys.argv) in (5, 7), "host manifest, host APK, diagnostics manifest, diagnostics APK, optional YParam manifest and APK"
    host, plugin = ET.parse(sys.argv[1]).getroot(), ET.parse(sys.argv[3]).getroot()
    check_host(host)
    check_plugin(plugin, "suite-diagnostics")
    assert host.get("package") == "com.yagay.YSuite"
    assert plugin.get("package") == "com.yagay.ysuite.extension.diagnostics"
    with zipfile.ZipFile(sys.argv[4]) as apk:
        assert not any(n.startswith("META-INF/xposed/") or n.startswith("lib/") for n in apk.namelist())
    with zipfile.ZipFile(sys.argv[2]) as apk:
        # The host has no dependency on the independently built APK.
        assert not any(n.endswith("extension-diagnostics.apk") for n in apk.namelist())
    if len(sys.argv) == 7:
        param = ET.parse(sys.argv[5]).getroot()
        assert param.get("package") == "com.yagay.ysuite.extension.yparam"
        check_plugin(param, "yparam-settings")
        with zipfile.ZipFile(sys.argv[6]) as apk:
            assert not any(n.startswith("META-INF/xposed/") or n.startswith("lib/") for n in apk.namelist())
print("Independent extension boundary verified")
