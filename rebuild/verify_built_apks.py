#!/usr/bin/env python3
"""Verify built APK identities and a shared signer before exporting artifacts."""
import argparse
import re
import subprocess
from pathlib import Path
import tools
from verify_manifest_contract import verify_plugin

def verify(root, aapt, apksigner):
    host_gradle=(root/"host/build.gradle").read_text()
    package=re.search(r"(?m)^\s*applicationId\s+'([^']+)'",host_gradle).group(1)
    assert package=="com.yagay.YSuite.plugins", "Unexpected host package"
    host_code=re.search(r"(?m)^\s*versionCode\s+(\d+)",host_gradle).group(1)
    host_name=re.search(r"(?m)^\s*versionName\s+'([^']+)'",host_gradle).group(1)
    targets=[(root/"host/build/outputs/apk/debug",package,host_code,host_name)]
    targets += [(root/"plugins"/p["id"]/"app/build/outputs/apk/debug",p["package"],str(p["versionCode"]),p["version"]) for p in tools.discover(root/"plugins") if p["enabled"]]
    specs={p["package"]:p for p in tools.discover(root/"plugins") if p["enabled"]}
    signers=set()
    for folder,pkg,code,name in targets:
        apks=list(folder.glob("*.apk"))
        assert len(apks)==1, f"Expected one APK in {folder}; found {len(apks)}"
        apk=apks[0]
        result=subprocess.check_output([aapt,"dump","badging",str(apk)],text=True)
        match=re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'",result,re.M)
        assert match and match.groups()==(pkg,code,name), f"APK identity mismatch: {apk}"
        if pkg in specs: verify_plugin(apk,specs[pkg])
        cert=subprocess.check_output([apksigner,"verify","--min-sdk-version","31","--print-certs",str(apk)],text=True)
        digests=re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$",cert,re.M)
        assert len(digests)==1, f"Expected one signer: {apk}"
        signers.add(digests[0].lower())
        print(f"Verified {pkg} {name} ({code})")
    assert len(signers)==1, "Host and plugins must share a signing certificate"

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--aapt",required=True)
    p.add_argument("--apksigner",required=True)
    args=p.parse_args()
    verify(tools.HERE,args.aapt,args.apksigner)
