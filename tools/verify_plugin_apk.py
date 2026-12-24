"""Check generated APK identity, architecture and APK signature."""
import json
import os
import re
import subprocess
import sys
import zipfile
import tomllib
import xml.etree.ElementTree as ET
from pathlib import Path

root=Path(sys.argv[1]);variant=sys.argv[2]
assert variant in ("debug","release")
spec=json.loads((root/"plugin.json").read_text())
protocol=tomllib.loads((root/"ycommon.toml").read_text())["plugin"]
launcher_icons=protocol.get("launcherIcons",False)
apks=list((root/"app/build/outputs/apk"/variant).glob("*.apk"))
assert len(apks)==1,apks
apk=apks[0]
tools=Path(os.environ["ANDROID_HOME"])/"build-tools/36.0.0"
badging=subprocess.check_output([str(tools/"aapt2"),"dump","badging",str(apk)],text=True)
assert f"name='{spec['applicationId']}'" in badging
assert f"versionCode='{spec['versionCode']}'" in badging
assert f"versionName='{spec['version']}'" in badging
with zipfile.ZipFile(apk) as archive:
    names=archive.namelist()
    assert all(p.startswith("lib/arm64-v8a/") for p in names if p.startswith("lib/") and p.endswith(".so"))
    hook="META-INF/xposed/java_init.list" in names
    migration=spec.get("migration")
    assert hook==(spec["profile"]=="hook" or bool(migration and migration["hooks"])),"Unexpected Hook entry"
    if migration:
        if hook:
            assert archive.read("META-INF/xposed/java_init.list").decode().splitlines()==migration["hooks"]
            assert archive.read("META-INF/xposed/module.prop").decode().splitlines()==[
                "minApiVersion=102","targetApiVersion=102","staticScope=false","exceptionMode=protective","autoHotReload=true"]
        if migration["scopes"]:
            assert archive.read("META-INF/xposed/scope.list").decode().splitlines()==migration["scopes"]
        else: assert "META-INF/xposed/scope.list" not in names
        dex=[archive.read(name) for name in names if re.fullmatch(r"classes[0-9]*[.]dex",name)]
        for class_name in (migration["entry"],migration["runtime"],"com.yagay.ysuite.plugin.CommonPluginApplication"):
            marker = ("L"+class_name.replace(".","/")+";").encode()
            assert any(marker in body for body in dex),f"missing {class_name}"
        assert not any(b"Lcom/yagay/ysuite/standalone/StandaloneLauncherActivity;" in body for body in dex)
if migration or launcher_icons:
    sdk=Path(os.environ["ANDROID_HOME"])
    analyzer=next(p for p in sorted((sdk/"cmdline-tools").glob("*/bin/apkanalyzer"),reverse=True) if p.is_file())
    manifest=ET.fromstring(subprocess.check_output([str(analyzer),"manifest","print",str(apk)]))
    a="{http://schemas.android.com/apk/res/android}"
    app=manifest.find("application")
    entry=protocol["entry"]
    components=app.findall("activity")+app.findall("activity-alias")
    entries=[x for x in components
             if any(n.get(a+"name")=="com.yagay.ycommon.PLUGIN_ENTRY" for n in x.findall("intent-filter/action"))]
    assert len(entries)==1 and entries[0].get(a+"targetActivity")==entry
    assert entries[0].get(a+"enabled") != "false" and entries[0].get(a+"exported") == "true"
    assert any(x.get(a+"name") == entry and x.get(a+"enabled") != "false" for x in app.findall("activity"))
    metadata={node.get(a+"name"):node.get(a+"value") for node in entries[0].findall("meta-data")}
    assert metadata["com.yagay.ycommon.SDK_VERSION"]==spec["common"]["version"] and metadata["com.yagay.ycommon.PLUGIN_ID"]==spec["id"]
    if launcher_icons:
        desktop = [x for x in components
                   if any(n.get(a+"name") in {"android.intent.category.LAUNCHER", "android.intent.category.LEANBACK_LAUNCHER"}
                          for n in x.findall("intent-filter/category"))]
        assert len(desktop) == 1 and desktop[0].get(a+"name") == spec["applicationId"] + ".PluginLauncher"
        assert desktop[0].get(a+"enabled") == "true" and desktop[0].get(a+"targetActivity") == entry
        controls = [x for x in app.findall("activity") if x.get(a+"name") ==
                    "com.yagay.common.sdk.plugin.YPluginLauncherActivity"]
        assert len(controls) == 1 and controls[0].get(a+"exported") == "true"
        assert controls[0].get(a+"enabled") != "false" and not controls[0].findall("intent-filter")
        app_meta = {node.get(a+"name"): node.get(a+"value") for node in app.findall("meta-data")}
        assert app_meta["com.yagay.ycommon.PLUGIN_LAUNCHER_ICONS"] == "true"
    if migration:
        assert launcher_icons, "Migrated YSuite plugins should retain the shared launcher policy"
        managed, = [p for p in app.findall("provider")
                   if p.get(a+"authorities")==spec["applicationId"]+".ycommon.managed-page"]
        assert managed.get(a+"permission")=="com.yagay.YSuite.plugins.MANAGED_PAGE"
        assert managed.get(a+"exported")=="true" and managed.get(a+"grantUriPermissions")=="false"
        if any(m.get(a+"name")=="com.yagay.ysuite.plugin.MANAGED_CONSENT" for m in app.findall("meta-data")):
            consent, = [p for p in app.findall("provider")
                        if p.get(a+"authorities")==spec["applicationId"]+".ycommon.managed-consent"]
            assert consent.get(a+"exported")=="false"
            assert [g.attrib for g in consent.findall("grant-uri-permission")]==[{a+"path":"/settings"}]
            consent_class=consent.get(a+"name").replace(".","/")
            assert any(("L"+consent_class+";").encode() in body for body in dex)
            activity_class="com.yagay.ysuite.plugin.SuiteManagedConsentActivity"
            assert any(node.get(a+"name")==activity_class and node.get(a+"exported")=="true"
                       for node in app.findall("activity"))
            assert any(("L"+activity_class.replace(".","/")+";").encode() in body for body in dex)
        name = managed.get(a+"name")
        assert name and not name.startswith(".")
        assert any(("L"+name.replace(".","/")+";").encode() in body for body in dex), f"missing {name}"

        assert app.get(a+"name")=="com.yagay.ysuite.plugin.CommonPluginApplication"
        assert any(x.get(a+"name")=="com.yagay.ysuite.plugin.CommonDiagnosticsActivity" and x.get(a+"exported")=="false" for x in app.findall("activity"))

subprocess.run([str(tools/"apksigner"),"verify",str(apk)],check=True)
print("Verified:",apk)
