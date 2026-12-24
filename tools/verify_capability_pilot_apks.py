#!/usr/bin/env python3
"""Verify exact capability pilot install identities, scopes and signature interoperability."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

base, tools = map(Path, sys.argv[1:3])
a = "{http://schemas.android.com/apk/res/android}"
sdk=Path(os.environ["ANDROID_HOME"])
analyzer=next(p for p in sorted((sdk/"cmdline-tools").glob("*/bin/apkanalyzer"),reverse=True) if p.is_file())
XPOSED="META-INF/xposed/"
HOST="com.yagay.YSuite.capabilitypilot"
PKG="com.yagay.ysuite.capabilityfixture."
apk_names={
    "YSuite-capability-pilot.apk": (HOST,None),
    "Extension-Alpha.apk": (PKG+"alpha","1;hook:pilot.observe@1;hook:yparam.textscale@1;root:pilot.identity@1"),
    "Extension-Beta.apk": (PKG+"beta","1;hook:pilot.observe@1;hook:yparam.textscale@1;root:pilot.identity@1"),
    "Extension-Alpha-Update.apk": (PKG+"alpha","1;hook:pilot.observe@1;hook:yparam.textscale@1"),
}
if "--yparam" in sys.argv[3:]:
    apk_names["YParam-hosted-trial.apk"]=("com.yagay.yparam.hostedtest","1;hook:yparam.textscale@1")
if "--ydiag" in sys.argv[3:]:
    apk_names["YDiag-hosted-trial.apk"]=("com.yagay.ydiag.hostedtest","1;root:ydiag.processsummary@1;hook:ydiag.activityresume@1")
if "--ytaskmanager" in sys.argv[3:]:
    apk_names["YTaskManager-hosted-trial.apk"]=("com.yagay.YTaskManager.hostedtest","1;root:ytaskmanager.systemsummary@1")
if "--ynfc-status" in sys.argv[3:]:
    apk_names["YNFC-status-trial.apk"]=("com.yagay.YNFC.hostedtest","")
if "--standard-ui" in sys.argv[3:]:
    for plugin in ("yfiles","ydownload"):
        apk_names[plugin+"-hosted-standard.apk"]=("com.yagay."+plugin+".hostedtest","standard-ui")
if "--managed-status" in sys.argv[3:]:
    catalog = Path(__file__).resolve().parents[1] / "plugin-host/hosted-status/extensions.json"
    for plugin, row in json.loads(catalog.read_text()).items():
        apk_names[plugin+"-hosted-status.apk"]=(row["package"],"managed-status")
def require_dex_class(apk, name):
    assert name and not name.startswith("."), (apk, "unqualified component", name)
    descriptor = "L" + name.replace(".", "/") + ";"
    result = subprocess.run(
        [str(analyzer), "dex", "code", "--class", name, str(apk)],
        capture_output=True, text=True, timeout=60,
    )
    assert result.returncode == 0 and any(
        line.startswith(".class ") and line.rstrip().endswith(" " + descriptor)
        for line in result.stdout.splitlines()
    ), (apk, "manifest component missing from DEX", name, result.stderr[:500])

signers=set()
for name,(package,declaration) in apk_names.items():
    apk=base/name
    manifest=ET.fromstring(subprocess.check_output([str(analyzer),"manifest","print",str(apk)]))
    assert manifest.get("package")==package,(apk,manifest.get("package"))
    signer=subprocess.check_output([str(tools/"apksigner"),"verify","--print-certs",str(apk)],text=True)
    cert=re.findall(r"certificate SHA-256 digest: (\w+)",signer)
    assert len(cert)==1,apk
    signers.update(cert)
    app=manifest.find("application")
    with zipfile.ZipFile(apk) as z:
        entries=[n for n in z.namelist() if n.startswith(XPOSED)]
        if declaration is None:
            assert z.read(XPOSED+"java_init.list").decode().strip()=="com.yagay.ysuite.pilot.PilotHook"
            assert set(z.read(XPOSED+"scope.list").decode().splitlines())=={PKG+"alpha",PKG+"beta"}
            assert "staticScope=false" in z.read(XPOSED+"module.prop").decode()
            provider=next(p for p in app.findall("provider") if p.get(a+"authorities")==HOST+".extension.pilot")
            assert provider.get(a+"permission")==HOST+".OBSERVE" and provider.get(a+"grantUriPermissions")=="false"
            permissions=[p for p in manifest.findall("permission") if p.get(a+"name")==HOST+".OBSERVE"]
            assert len(permissions)==1,(apk,[p.attrib for p in permissions])
            protection=permissions[0].get(a+"protectionLevel","")
            # apkanalyzer can print the compiled enum as a decimal/hex integer.
            assert protection=="signature" or (re.fullmatch(r"(?:0x[0-9a-fA-F]+|[0-9]+)",protection)
                    and int(protection,16 if protection.startswith("0x") else 10)==2), protection
            assert any(act.get(a+"name")=="com.yagay.ysuite.pilot.PilotActivity" and act.get(a+"exported")=="false" for act in app.findall("activity"))
        else:
            assert not entries and "assets/xposed_init" not in z.namelist()
            if name in {"YDiag-hosted-trial.apk","YTaskManager-hosted-trial.apk"}:
                assert not app.findall("service") and not app.findall("provider")
                assert not any(p.get(a+"name") in {
                    "android.permission.QUERY_ALL_PACKAGES", "android.permission.FOREGROUND_SERVICE",
                    "android.permission.FOREGROUND_SERVICE_DATA_SYNC"
                } for p in manifest.findall("uses-permission"))
                alias=next(x for x in app.findall("activity-alias") if x.get(a+"name").endswith(".HostedCapabilityEntry"))
                assert alias.get(a+"permission")==HOST+".OBSERVE"
            assert not any(n.get(a+"name")=="android.intent.category.LAUNCHER" for n in app.findall(".//intent-filter/category"))
            if declaration not in {"", "managed-status"}:
                assert any(n.get(a+"name")=="com.yagay.ycommon.CAPABILITY_EXTENSION" for n in app.findall(".//intent-filter/action"))
            metadata={p.get(a+"name"):p.get(a+"value") for p in app.findall("meta-data")}
            if declaration == "":
                assert set(metadata)=={"com.yagay.ysuite.NFC_STATUS_ONLY"}
                assert metadata["com.yagay.ysuite.NFC_STATUS_ONLY"] in {"true","0xffffffff","-1"}
                assert {p.get(a+"name") for p in manifest.findall("uses-permission")}=={"android.permission.NFC"}
                assert not any(app.findall(kind) for kind in ("receiver","service","activity","activity-alias"))
                endpoint,=app.findall("provider")
                require_dex_class(apk, endpoint.get(a+"name"))
                assert endpoint.get(a+"authorities")==package+".ycommon.managed-page"
                assert endpoint.get(a+"permission")==HOST+".OBSERVE"
                assert endpoint.get(a+"exported")=="true" and endpoint.get(a+"grantUriPermissions")=="false"
            elif declaration == "managed-status":
                assert set(metadata)=={"com.yagay.ysuite.MANAGED_STATUS_ONLY"}
                assert metadata["com.yagay.ysuite.MANAGED_STATUS_ONLY"] in {"true","0xffffffff","-1"}
                assert not manifest.findall("uses-permission")
                assert not any(app.findall(kind) for kind in ("receiver","service","activity","activity-alias"))
                endpoint,=app.findall("provider")
                assert endpoint.get(a+"authorities")==package+".ycommon.managed-page"
                assert endpoint.get(a+"permission")==HOST+".OBSERVE"
                assert endpoint.get(a+"exported")=="true" and endpoint.get(a+"grantUriPermissions")=="false"
                require_dex_class(apk, endpoint.get(a+"name"))
            elif declaration == "standard-ui":
                assert metadata.get("com.yagay.ysuite.STANDARD_UI_ONLY") in {"true","0xffffffff","-1"}
                assert "com.yagay.ycommon.HOST_CAPABILITIES" not in metadata
                assert not metadata.get("com.yagay.ysuite.plugin.RUNTIME")
                entries=[x for x in app.findall("activity-alias") if x.get(a+"exported")=="true"]
                entry,=entries
                require_dex_class(apk, entry.get(a+"targetActivity"))
                assert entry.get(a+"permission")==HOST+".OBSERVE"
                assert entry.get(a+"targetActivity").endswith(".HostedStandardActivity")
                assert not any("YFilesAutomationReceiver" in n.get(a+"name","") for n in app.findall("receiver"))
                assert not any("YFilesDocumentsProvider" in n.get(a+"name","") for n in app.findall("provider"))
                pages=[p for p in app.findall("provider") if p.get(a+"authorities")==package+".ycommon.managed-page"]
                endpoint,=pages
                require_dex_class(apk, endpoint.get(a+"name"))
                assert endpoint.get(a+"permission")==HOST+".OBSERVE"
                assert endpoint.get(a+"exported")=="true" and endpoint.get(a+"grantUriPermissions")=="false"
                assert not any("YDownloadCaptureActivity" in n.get(a+"name","") for n in app.findall("activity"))
            else:
                assert metadata.get("com.yagay.ycommon.HOST_CAPABILITIES")==declaration
            assert manifest.get(a+"versionCode")==("2" if "Update" in name else "1")
assert len(signers)==1,"All fixtures and the host must be signed by the same build key"
print("One pilot host identity, one bounded LSPosed entry, two optional fixtures and one compatible update verified")
