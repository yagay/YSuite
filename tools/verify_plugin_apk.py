"""Check generated APK identity, architecture and APK signature."""
import json
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

root=Path(sys.argv[1]);variant=sys.argv[2]
assert variant in ("debug","release")
spec=json.loads((root/"plugin.json").read_text())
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
    assert hook==(spec["profile"]=="hook"),"Unexpected Hook entry"
subprocess.run([str(tools/"apksigner"),"verify",str(apk)],check=True)
print("Verified:",apk)
