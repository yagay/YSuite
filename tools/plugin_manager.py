#!/usr/bin/env python3
"""Independent APK projects in YSuite. No runtime catalog or plugin allowlist."""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import tomllib
from pathlib import Path
from xml.sax.saxutils import escape

ROOT = Path(__file__).resolve().parents[1]
TEMPLATE = ROOT / "templates/plugin"
PROFILES = {"minimal": "minimal", "standard": "standard", "hook": "hook",
            "automation": "automation", "media": "media", "floating": "standard"}
ID = r"[a-z][a-z0-9-]{0,63}"
PACKAGE = r"[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+"
VERSION = r"(?:0|[1-9][0-9]{0,7})\.(?:0|[1-9][0-9]{0,7})\.(?:0|[1-9][0-9]{0,7})"
SHA = r"[0-9a-f]{40}"

def require(ok, message):
    if not ok:
        raise ValueError(message)

def read(path):
    return json.loads(path.read_text(encoding="utf-8"))

def write(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False)+"\n", encoding="utf-8")

def lock_check(lock):
    require(lock["repository"] == "yagay/YCommon", "Invalid SDK repository")
    require(re.fullmatch(SHA, lock["commit"]), "SDK must be pinned to full SHA")
    require(re.fullmatch(VERSION, lock["version"]), "Invalid SDK version")

def folder(root, plugin):
    require(re.fullmatch(ID, plugin), "Invalid plugin ID")
    path = root / "plugins" / plugin
    require(not path.is_symlink(), "Plugin directory must not be a symlink")
    return path

def catalog(root):
    return sorted(p.parent for p in (root/"plugins").glob("*/plugin.json"))

def check(path):
    spec = read(path/"plugin.json")
    require(spec["schema"] == 1 and spec["id"] == path.name and re.fullmatch(ID, spec["id"]), "Invalid descriptor ID")
    require(re.fullmatch(PACKAGE, spec["applicationId"]), "Invalid package")
    require(re.fullmatch(VERSION, spec["version"]), "Use numeric x.y.z")
    require(type(spec["versionCode"]) is int and 1 <= spec["versionCode"] <= 2100000000, "Invalid versionCode")
    lock_check(spec["common"])
    require(spec["profile"] in PROFILES, "Unknown profile")
    cfg = tomllib.loads((path/"ycommon.toml").read_text())
    require(cfg["project"]["id"] == spec["id"] and cfg["sdk"]["version"] == spec["common"]["version"], "YCommon descriptor drift")
    migration = spec.get("migration")
    entry = spec["applicationId"] + ".MainActivity"
    if migration:
        require(re.fullmatch(r"apps/[A-Za-z0-9_-]+/feature", migration["source"]), "Invalid migrated source")
        require(re.fullmatch(r":[a-z][a-z0-9-]*-feature", migration["module"]), "Invalid migrated module")
        require(all(re.fullmatch(PACKAGE, migration[k]) for k in ("entry", "runtime")), "Invalid migrated runtime")
        require(all(re.fullmatch(PACKAGE, hook) for hook in migration["hooks"]), "Invalid migrated hook")
        entry = migration["entry"]
    require(cfg["plugin"]["generateManifest"] and cfg["plugin"]["entry"] == entry, "Plugin entry drift")
    require((path/"settings.gradle").is_file() and (path/"app/build.gradle").is_file(), "Missing independent Gradle project")
    require("id 'com.yagay.ycommon.android' version '"+spec["common"]["version"]+"'" in (path/"app/build.gradle").read_text(), "Gradle SDK drift")
    return spec

def inventory(root):
    specs = [check(p) for p in catalog(root)]
    require(len({s["applicationId"].lower() for s in specs}) == len(specs), "Duplicate applicationId")
    return specs

def create(root, plugin, name, package, profile, scopes):
    require(profile in PROFILES, "Unknown profile")
    require(re.fullmatch(PACKAGE, package), "Invalid applicationId")
    require(0 < len(name) <= 80 and not any(ord(c)<32 for c in name), "Invalid name")
    require(all(re.fullmatch(PACKAGE,s) for s in scopes) and len(set(scopes))==len(scopes), "Invalid or duplicate scope")
    require((profile=="hook") or not scopes, "Scope only supported for hook template")
    require(profile!="hook" or scopes, "Hook profile requires explicit --scope")
    dest = folder(root, plugin)
    require(not dest.exists(), "Plugin already exists")
    require(not any(x["applicationId"].lower()==package.lower() for x in inventory(root)), "Duplicate applicationId")
    lock = read(TEMPLATE/"common.lock.json")
    lock_check(lock)
    spec = dict(schema=1,id=plugin,name=name,applicationId=package,profile=profile,version="1.0.0",versionCode=1,common=lock)
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=dest.parent,prefix=".new-") as tmp:
        staged=Path(tmp)/plugin
        staged.mkdir()
        replacements={"@PACKAGE@":package,"@ID@":plugin,"@NAME@":name,"@COMMON_VERSION@":lock["version"]}
        for src in TEMPLATE.rglob("*"):
            if not src.is_file() or src.name=="common.lock.json":
                continue
            rel=str(src.relative_to(TEMPLATE)).replace("__PACKAGE__",package.replace(".","/"))
            target=staged/rel
            target.parent.mkdir(parents=True,exist_ok=True)
            content=src.read_text(encoding="utf-8")
            for token,value in replacements.items():
                content=content.replace(token,value)
            target.write_text(content,encoding="utf-8")
        write(staged/"plugin.json",spec)
        resources=staged/"app/src/main/res/values"
        resources.mkdir(parents=True)
        android_name=escape(name.replace("\\","\\\\").replace("'","\\'").replace('"','\\"').replace("@","\\@").replace("?","\\?"))
        (resources/"strings.xml").write_text('<resources><string name="app_name">'+android_name+'</string></resources>\n',encoding="utf-8")
        modules = "ui = true\n" if profile!="minimal" else ""
        if profile=="hook":
            modules+="hook-modern = true\ndexkit = true\n"
            metadata=staged/"app/src/main/resources/META-INF/xposed"
            metadata.mkdir(parents=True)
            (metadata/"scope.list").write_text("\n".join(scopes)+"\n")
            (metadata/"java_init.list").write_text(package+".PluginHook\n")
            (metadata/"module.prop").write_text("minApiVersion=102\ntargetApiVersion=102\nstaticScope=true\nexceptionMode=PROTECTIVE\nautoHotReload=true\n")
            java=staged/"app/src/main/java"/package.replace(".","/")/"PluginHook.java"
            java.write_text("package "+package+";\nimport io.github.libxposed.api.XposedModule;\n/** Empty entry: implement feature hooks separately. */\npublic final class PluginHook extends XposedModule {}\n")
        (staged/"ycommon.toml").write_text(f'[project]\nid = "{plugin}"\nprofile = "{PROFILES[profile]}"\n\n[sdk]\nversion = "{lock["version"]}"\n\n[modules]\n{modules}\n[plugin]\ngenerateManifest = true\nentry = "{package}.MainActivity"\nautoHost = true\nlauncherIcons = false\nrepository = "yagay/YSuite"\n',encoding="utf-8")
        check(staged)
        staged.rename(dest)
    return dest

def run(*args, cwd=None, capture=False):
    return subprocess.run([str(a) for a in args], cwd=cwd, check=True, text=True, stdout=subprocess.PIPE if capture else None).stdout

def import_subtree(root, plugin, tip):
    """Full-history subtree import without needing the optional git-subtree executable."""
    dest=folder(root,plugin)
    require(not dest.exists(),"Destination exists")
    require(not run("git","status","--porcelain",cwd=root,capture=True).strip(),"Clean tree required")
    head=run("git","rev-parse","HEAD",cwd=root,capture=True).strip()
    tip=run("git","rev-parse",tip+"^{commit}",cwd=root,capture=True).strip()
    require(re.fullmatch(SHA,tip),"Invalid import commit")
    prefix="plugins/"+plugin
    with tempfile.TemporaryDirectory(prefix="ysuite-import-") as tmp:
        env=dict(os.environ,GIT_INDEX_FILE=str(Path(tmp)/"index"))
        def index(*args):
            return subprocess.check_output(["git",*args],cwd=root,env=env,text=True).strip()
        index("read-tree",head)
        index("read-tree","--prefix="+prefix+"/",tip)
        tree=index("write-tree")
    message=f"Import {plugin} from {tip}\n\ngit-subtree-dir: {prefix}\ngit-subtree-mainline: {head}\ngit-subtree-split: {tip}"
    commit=run("git","commit-tree",tree,"-p",head,"-p",tip,"-m",message,cwd=root,capture=True).strip()
    run("git","merge","--ff-only",commit,cwd=root)
    return commit

def prepare(source, lock, gradle):
    lock_check(lock)
    require(run("git","rev-parse","HEAD",cwd=source,capture=True).strip()==lock["commit"], "YCommon checkout SHA mismatch")
    require(read(source/"common-version.json")["version"]==lock["version"], "YCommon version mismatch")
    require(not run("git","status","--porcelain","--untracked-files=no",cwd=source,capture=True).strip(), "YCommon checkout has modified tracked files")
    tasks=[":"+m+":publishAllPublicationsToSdkLocalRepository" for m in ("core","ui","sdk-hook","hook-modern","dexkit","media","services","androidx","compose","bom")]
    run(gradle,"-p",source/"common-build",*tasks,"--stacktrace")
    run(gradle,"-p",source/"common-gradle","publishAllPublicationsToSdkLocalRepository","--stacktrace")
    return source/"common-build/build/sdk-repository"

def build(path, repo, gradle, release):
    spec=check(path)
    require(repo.is_dir(), "SDK Maven repository missing")
    variant="Release" if release else "Debug"
    properties = ["-PycommonRepository="+str(repo.resolve())]
    if spec.get("migration") and not release and os.environ.get("GITHUB_REF_TYPE") == "branch":
        properties += ["-PySuitePluginActionsBranch="+os.environ["GITHUB_REF_NAME"]]
    run(gradle,"-p",path,*properties,":app:ycommonDoctor",":app:assemble"+variant,"--stacktrace")
    apks=list((path/"app/build/outputs/apk"/variant.lower()).glob("*.apk"))
    require(len(apks)==1,"Expected exactly one standalone APK")
    print(apks[0])
    return apks[0]

def select(root, paths=None, only=None):
    specs=inventory(root)
    tooling=paths is None or any(p.startswith(("templates/plugin/","tools/tests/test_plugin_manager.py","tools/plugin_manager.py","tools/verify_plugin_apk.py",".github/workflows/plugins-")) for p in paths)
    def affected(spec):
        if any(p.startswith("plugins/"+spec["id"]+"/") for p in paths):
            return True
        migration = spec.get("migration")
        if not migration:
            return False
        shared = ("plugins/feature-build/", "libs/", "gradle/", migration["source"]+"/")
        if spec["id"] in {"yfiles","ydownload"}:
            shared += ("next/",)
        if spec["id"] == "yfloat":
            shared += ("apps/YFloat/ppocr-sdk/",)
        return any(p.startswith(shared) for p in paths)
    chosen=[s for s in specs if (not only or s["id"]==only) and (only or tooling or affected(s))]
    require(not only or chosen,"Unknown plugin")
    return {"include":[{"id":s["id"],"commit":s["common"]["commit"],"version":s["common"]["version"]} for s in chosen]},bool(tooling and not only)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root",type=Path,default=ROOT)
    sub=parser.add_subparsers(dest="action",required=True)
    p=sub.add_parser("create"); p.add_argument("id");p.add_argument("--name",required=True);p.add_argument("--package",required=True);p.add_argument("--profile",choices=PROFILES,default="standard");p.add_argument("--scope",action="append",default=[])
    sub.add_parser("list");sub.add_parser("check")
    p=sub.add_parser("plan");p.add_argument("--base");p.add_argument("--head",default="HEAD");p.add_argument("--plugin");p.add_argument("--github-output",type=Path)
    for name in ("prepare","build"):
        p=sub.add_parser(name);p.add_argument("id");p.add_argument("--gradle",default="gradle")
        if name=="prepare":p.add_argument("--sdk-source",type=Path,required=True)
        else:p.add_argument("--sdk-repo",type=Path,required=True);p.add_argument("--release",action="store_true")
    p=sub.add_parser("version");p.add_argument("id");p.add_argument("version");p.add_argument("code",type=int)
    p=sub.add_parser("update-common");p.add_argument("id");p.add_argument("--commit",required=True);p.add_argument("--version",required=True)
    p=sub.add_parser("tag");p.add_argument("id")
    p=sub.add_parser("release-info");p.add_argument("tag");p.add_argument("--github-output",type=Path)
    p=sub.add_parser("import");p.add_argument("id");p.add_argument("repository");p.add_argument("ref");p.add_argument("--execute",action="store_true");p.add_argument("--track-upstream",action="store_true")
    a=parser.parse_args();root=a.root.resolve()
    if a.action=="create":print(create(root,a.id,a.name,a.package,a.profile,a.scope))
    elif a.action in ("list","check"):
        print(json.dumps(inventory(root),ensure_ascii=False,indent=2))
        if a.action=="list":
            for f in sorted((root/"plugins").iterdir()):
                if f.is_dir() and not f.name.startswith(".") and f.name!="feature-build" and not (f/"plugin.json").exists():print("Imported / not integrated:",f.name)
    elif a.action=="plan":
        paths=None
        if a.base and a.base.strip("0"):
            try:paths=run("git","diff","--name-only","-z",a.base,a.head,cwd=root,capture=True).split("\0")
            except subprocess.CalledProcessError:pass
        matrix,fixture=select(root,paths,a.plugin)
        values={"matrix":json.dumps(matrix,separators=(",",":")),"count":str(len(matrix["include"])),"fixture":str(fixture).lower()}
        print(values)
        if a.github_output:
            with a.github_output.open("a") as f:
                for k,v in values.items():f.write(f"{k}={v}\n")
    elif a.action=="release-info":
        match=re.fullmatch("plugin/("+ID+")/v("+VERSION+")",a.tag)
        require(match,"Invalid plugin tag")
        spec=check(folder(root,match[1]))
        require(spec["version"]==match[2],"Tag version mismatch")
        values={"id":spec["id"],"version":spec["version"],"commit":spec["common"]["commit"],"package":spec["applicationId"],"code":str(spec["versionCode"])}
        print(values)
        if a.github_output:
            with a.github_output.open("a") as f:
                for k,v in values.items():f.write(f"{k}={v}\n")
    elif a.action=="import":
        dest=folder(root,a.id)
        require(not dest.exists(),"Destination exists")
        require(re.fullmatch(r"[A-Za-z0-9-]+/[A-Za-z0-9_.-]+",a.repository) and not a.repository.endswith(("/.","/..")),"Expected owner/repository")
        require(not a.ref.startswith("-") and a.ref,"Invalid ref")
        print("Import history into",dest,"from",a.repository,a.ref)
        if a.execute:
            require(not run("git","status","--porcelain",cwd=root,capture=True).strip(),"Clean tree required")
            run("git","fetch","https://github.com/"+a.repository+".git",a.ref,cwd=root)
            import_subtree(root,a.id,"FETCH_HEAD")
            if a.track_upstream:
                from upstream_manager import discover,track
                remote=discover(a.repository)
                track(root,a.id,a.repository,remote["repository"],remote["branch"],24)
                print("Upstream descriptor created; commit it before syncing.")
    else:
        path=folder(root,a.id);spec=check(path)
        if a.action=="prepare":print(prepare(a.sdk_source.resolve(),spec["common"],a.gradle))
        elif a.action=="build":build(path,a.sdk_repo,a.gradle,a.release)
        elif a.action=="version":
            require(re.fullmatch(VERSION,a.version) and tuple(map(int,a.version.split(".")))>tuple(map(int,spec["version"].split("."))),"Version must increase")
            require(spec["versionCode"]<a.code<=2100000000,"versionCode must increase")
            spec.update(version=a.version,versionCode=a.code);write(path/"plugin.json",spec)
        elif a.action=="update-common":
            new=dict(spec["common"],commit=a.commit,version=a.version);lock_check(new)
            old=spec["common"]["version"]
            for f,pattern in ((path/"ycommon.toml",f'version = "{old}"'),(path/"app/build.gradle",f"id 'com.yagay.ycommon.android' version '{old}'")):
                content=f.read_text();require(content.count(pattern)==1,"Unexpected SDK declaration");f.write_text(content.replace(pattern,pattern.replace(old,a.version)))
            spec["common"]=new;write(path/"plugin.json",spec);check(path)
        elif a.action=="tag":
            require(not run("git","status","--porcelain",cwd=root,capture=True).strip(),"Commit changes before tagging")
            tag="plugin/"+a.id+"/v"+spec["version"];run("git","tag",tag,cwd=root);print("Local tag:",tag)
if __name__=="__main__":
    try:main()
    except (ValueError,KeyError,OSError,subprocess.CalledProcessError) as exc:
        sys.exit(str(exc))
