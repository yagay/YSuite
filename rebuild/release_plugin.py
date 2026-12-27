#!/usr/bin/env python3
"""Prepare one independently signed APK and immutable update metadata; previews cannot be released."""
import argparse, hashlib, os, re, shutil, subprocess, tempfile
from pathlib import Path
import tools


def verify(root, plugin, apk, destination, certificate, apksigner='apksigner', aapt='aapt'):
    spec=tools.check(tools.path_for(root,plugin));tools.need(spec['enabled'],'Plugin disabled')
    tools.need(not spec.get('previewOnly') and not str(spec.get('migrationState','')).startswith('partial'),'Incomplete migration; release refused')
    tools.need(re.fullmatch(r'[0-9a-fA-F]{64}',certificate),'Missing trusted release certificate SHA-256')
    tools.need(apk.is_file() and not apk.is_symlink(),'APK missing')
    result=subprocess.check_output([apksigner,'verify','--min-sdk-version','31','--print-certs',str(apk)],text=True)
    signers=re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$',result,re.M)
    tools.need(len(signers)==1 and signers[0].lower()==certificate.lower(),'APK signing identity mismatch')
    details=subprocess.check_output([aapt,'dump','badging',str(apk)],text=True)
    match=re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'",details,re.M)
    tools.need(match and match.groups()==(spec['package'],str(spec['versionCode']),spec['version']),'APK identity/version mismatch')
    import zipfile
    with zipfile.ZipFile(apk) as z:
        abis={n.split('/')[1] for n in z.namelist() if n.startswith('lib/') and n.endswith('.so')}
    tools.need(abis<={'arm64-v8a'},'APK contains non-arm64 native code')
    name=f'{plugin}-{spec["version"]}-{spec["versionCode"]}.apk';destination=destination.resolve()
    tools.need(not destination.exists(),'Release directory already exists');destination.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent,prefix='.release-') as d:
        out=Path(d)/'bundle';out.mkdir();copy=out/name;shutil.copyfile(apk,copy)
        with copy.open('rb') as stream: digest=hashlib.file_digest(stream,'sha256').hexdigest()
        tools.write(out/'plugin-release.json',{'schema':1,'id':plugin,'package':spec['package'],'version':spec['version'],'versionCode':spec['versionCode'],
            'common':spec['common'],'suiteSdk':spec['suiteSdk'],'sha256':digest,'certificateSha256':certificate.lower(),'size':copy.stat().st_size,'apk':name})
        out.rename(destination)
    return destination


def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('plugin');p.add_argument('apk',type=Path);p.add_argument('destination',type=Path)
    p.add_argument('--root',type=Path,default=tools.HERE/'plugins');p.add_argument('--apksigner',default='apksigner');p.add_argument('--aapt',default='aapt');a=p.parse_args()
    print(verify(a.root,a.plugin,a.apk,a.destination,os.environ.get('YSUITE_RELEASE_CERT_SHA256',''),a.apksigner,a.aapt))
if __name__=='__main__':main()
