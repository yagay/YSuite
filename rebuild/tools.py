#!/usr/bin/env python3
"""Independent dynamic plugin source projects. No fixed plugin list or host Gradle dependency."""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from xml.sax.saxutils import escape
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
TEMPLATE = HERE / "templates/plugin"
COMMON = json.loads((HERE/"common.lock.json").read_text())["version"]
SDK = "1.0.0-alpha.1"
NS = "{http://schemas.android.com/apk/res/android}"
CAPS = {"ROOT","LSPOSED","SHIZUKU","ACCESSIBILITY","NOTIFICATION_LISTENER","OVERLAY","NOTIFICATIONS","ALL_FILES","NFC","NETWORK"}
def need(ok,msg):
    if not ok: raise ValueError(msg)
def safe(value): return isinstance(value,str) and re.fullmatch(r"[a-z][a-z0-9-]{0,63}",value)
def path_for(root,plugin):
    need(safe(plugin),"Invalid ID")
    value=root/plugin
    need(not value.is_symlink(),"Symlink plugin path")
    return value
def read(path): return json.loads(path.read_text(encoding="utf-8"))
def write(path,obj):
    with tempfile.NamedTemporaryFile(mode="w",encoding="utf-8",dir=path.parent,delete=False) as f:
        t=Path(f.name);json.dump(obj,f,indent=2);f.write("\n")
    os.replace(t,path)
def check(path):
    spec=read(path/"plugin.json")
    need(spec.get("id")==path.name and safe(spec["id"]),"Descriptor ID mismatch")
    need(spec.get("common")==COMMON and spec.get("suiteSdk")==SDK,"SDK pin mismatch")
    need(type(spec.get("enabled")) is bool,"Missing enabled state")
    need(re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+",spec["package"]),"Invalid package")
    need(not spec["package"].lower().endswith((".suitepreview", ".preview")), "Preview application IDs are no longer supported")
    need("previewOnly" not in spec, "Obsolete preview descriptor field")
    need(re.fullmatch(r"\d+\.\d+\.\d+(?:-[a-zA-Z0-9.-]+)?",spec["version"]),"Invalid version")
    need(type(spec.get("versionCode")) is int and 1<=spec["versionCode"]<=2100000000,"Invalid code")
    if spec.get("originalPackage"):
        need(spec["package"] == spec["originalPackage"], "Plugin must retain original package identity")
    upstream=spec.get("upstream")
    if upstream is not None:
        need(isinstance(upstream,dict) and re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+",upstream.get("repository","")),"Invalid upstream")
        need(isinstance(upstream.get("branch"),str) and re.fullmatch(r"[A-Za-z0-9_./-]+",upstream["branch"]) and ".." not in upstream["branch"],"Invalid upstream branch")
        need(upstream.get("commit") is None or re.fullmatch(r"[0-9a-f]{40}",upstream["commit"]),"Invalid upstream revision")
    need(set(spec["capabilities"])<=CAPS and len(set(spec["capabilities"]))==len(spec["capabilities"]),"Invalid capabilities")
    gradle=(path/"app/build.gradle").read_text()
    for dep in (f"com.yagay.ycommon:common-bom:{COMMON}","com.yagay.ycommon:common-core",f"com.yagay.ysuite:plugin-sdk:{SDK}"):
        need(dep in gradle,f"Missing SDK dependency: {dep}")
    app=ET.parse(path/"app/src/main/AndroidManifest.xml").getroot()
    need(not app.findall("uses-permission") and not app.findall("uses-permission-sdk-23"),"Plugin must use host permissions")
    services=app.findall("application/service")
    need(len(services)==1 and services[0].get(NS+"permission")=="com.yagay.ysuite.plugin.HOST","Invalid service boundary")
    need(not app.findall("application/activity") and not app.findall("application/receiver"),"Plugin cannot own activities or receivers")
    need(any(a.get(NS+"name")=="com.yagay.ysuite.plugin.BIND" for a in services[0].findall("intent-filter/action")),"Missing protocol declaration")
    application=app.find("application");need(application is not None,"Application missing")
    metadata={m.get(NS+"name"):m.get(NS+"value") for m in services[0].findall("meta-data")}
    need(metadata.get("ysuite.plugin.id")=="${pluginId}" and metadata.get("ysuite.plugin.api")=="1" and metadata.get("ysuite.plugin.common")==COMMON and metadata.get("ysuite.plugin.capabilities")=="${pluginCapabilities}","Manifest SDK protocol mismatch")
    need(all(p.get(NS+"exported")=="false" for p in application.findall("provider")),"Plugin provider must be private")
    def source(name):
        if isinstance(name,str) and name.startswith("."):
            ns=re.search(r"(?m)^\s*namespace\s+['\"]([A-Za-z0-9_.]+)['\"]",gradle);need(ns,"Missing namespace");name=ns.group(1)+name
        need(isinstance(name,str) and re.fullmatch(r"[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)+",name),"Invalid source entry name")
        stem=Path(*name.split("."));matches=[path/"app/src/main"/lang/stem.with_suffix(ext) for lang in ("java","kotlin") for ext in (".java",".kt")]
        found=[p for p in matches if p.is_file()];need(len(found)==1,"Missing or ambiguous SDK entry "+name);return found[0].read_text()
    common_source=source(application.get(NS+"name"));suite_source=source(services[0].get(NS+"name"))
    need("com.yagay.common.sdk" in common_source and "YCommonAndroid.init(" in common_source,"Missing actual Common initialization")
    need("com.yagay.ysuite.pluginsdk" in suite_source and "HostedPluginService" in suite_source,"Missing actual Suite SDK entry")
    need(not any(p.name in {"java_init.list","native_init.list","xposed_init"} for p in (path/"app/src/main").rglob("*")),"Plugin cannot register independent Xposed entry")
    return spec
def discover(root):
    result=[check(p.parent) for p in sorted(root.glob("*/plugin.json")) if not p.parent.is_symlink()]
    need(len({x["package"].lower() for x in result})==len(result),"Duplicate packages")
    return result
def create(root,plugin,name,package,capabilities):
    dest=path_for(root,plugin)
    need(not dest.exists(),"Plugin exists")
    need(re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+",package),"Invalid package")
    need(name.strip() and len(name)<=80 and not any(ord(c)<32 for c in name),"Invalid name")
    need(package.lower() not in {x["package"].lower() for x in discover(root)},"Duplicate package")
    root.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=root,prefix=".create-") as tmp:
        stage=Path(tmp)/plugin;stage.mkdir()
        for source in TEMPLATE.rglob("*"):
            if source.is_file():
                target=stage/str(source.relative_to(TEMPLATE)).replace("__PACKAGE__",package.replace(".","/"))
                target.parent.mkdir(parents=True,exist_ok=True)
                xml=escape(name.replace("\\","\\\\").replace("'","\\'").replace('"','\\"'))
                target.write_text(source.read_text().replace("@ID@",plugin).replace("@PACKAGE@",package).replace("@NAME_XML@",xml))
        write(stage/"plugin.json",{"id":plugin,"name":name,"package":package,"version":"1.0.0","versionCode":1,
            "enabled":True,"common":COMMON,"suiteSdk":SDK,"capabilities":capabilities,"upstream":None})
        check(stage);stage.rename(dest)
def set_enabled(root,plugin,enabled):
    folder=path_for(root,plugin);spec=check(folder);spec["enabled"]=enabled;write(folder/"plugin.json",spec)
def archive(root,plugin,destination):
    folder=path_for(root,plugin);check(folder)
    dest=destination.resolve();need(not dest.exists() and root.resolve() not in dest.parents and dest!=root.resolve(),"Unsafe archive destination")
    dest.parent.mkdir(parents=True,exist_ok=True);folder.rename(dest)
def restore(root,source,plugin):
    folder=path_for(root,plugin);need(not folder.exists(),"Plugin exists")
    spec=read(source/"plugin.json");need(spec["id"]==plugin,"ID mismatch")
    need(spec["package"].lower() not in {x["package"].lower() for x in discover(root)},"Duplicate package")
    need(not source.is_symlink(),"Symlink archive")
    root.mkdir(parents=True,exist_ok=True);source.rename(folder)
    try:check(folder)
    except Exception:folder.rename(source);raise
def plan(root,changed=None):
    plugins=[x["id"] for x in discover(root) if x["enabled"]]
    if changed is None or any(p.startswith(("rebuild/plugin-sdk/","rebuild/templates/","rebuild/tools.py","rebuild/common.lock.json","rebuild/build.gradle","rebuild/settings.gradle")) for p in changed):
        return plugins
    return [p for p in plugins if any(f.startswith("rebuild/plugins/"+p+"/") for f in changed)]
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root",type=Path,default=HERE/"plugins")
    sub=parser.add_subparsers(dest="action",required=True)
    a=sub.add_parser("new");a.add_argument("id");a.add_argument("--name",required=True);a.add_argument("--package",required=True);a.add_argument("--capability",action="append",default=[])
    for action in ("list","check","plan","release-check"):sub.add_parser(action)
    for action in ("enable","disable","archive","restore","build"):
        a=sub.add_parser(action);a.add_argument("id")
        if action in ("archive","restore"):a.add_argument("archive",type=Path)
        if action=="build":
            a.add_argument("--common-repo",type=Path,required=True);a.add_argument("--sdk-repo",type=Path,required=True);a.add_argument("--release",action="store_true");a.add_argument("--clean",action="store_true")
    args=parser.parse_args();root=args.root.resolve()
    if args.action=="new":create(root,args.id,args.name,args.package,args.capability)
    elif args.action in ("enable","disable"):set_enabled(root,args.id,args.action=="enable")
    elif args.action=="archive":archive(root,args.id,args.archive)
    elif args.action=="restore":restore(root,args.archive,args.id)
    elif args.action=="build":
        folder=path_for(root,args.id);spec=check(folder);need(spec["enabled"],"Plugin disabled")
        if args.release:
            need(not str(spec.get("migrationState","")).startswith("partial"),"Incomplete migration; release refused")
            need(not spec.get("originalPackage") or spec["package"] == spec["originalPackage"],"Release must use original package identity")
        subprocess.run(["gradle","-p",str(folder),f"-PycommonRepository={args.common_repo.resolve()}",f"-PsuiteSdkRepository={args.sdk_repo.resolve()}",*(["clean"] if args.clean else []),"assembleRelease" if args.release else "assembleDebug"],check=True)
    elif args.action=="plan":print(json.dumps(plan(root)))
    elif args.action=="release-check":
        pending=[x["id"] for x in discover(root) if x.get("enabled") and (str(x.get("migrationState","")).startswith("partial") or (x.get("originalPackage") and x["package"] != x["originalPackage"]))]
        need(not pending,"Incomplete migrations: "+", ".join(pending))
        print("No incomplete migration descriptors")
    else:print(json.dumps(discover(root),indent=2))
if __name__=="__main__":main()
