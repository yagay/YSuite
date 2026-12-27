#!/usr/bin/env python3
"""Inspect and stage upstream snapshots without overwriting independently migrated plugin code."""
import argparse, hashlib, json, re, subprocess, tempfile, tarfile
from pathlib import Path
import tools

def git(*args, cwd=None):
    return subprocess.check_output(["git", "-c", "protocol.file.allow=never", *args], cwd=cwd)

def valid(repo,branch):
    tools.need(re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+",repo) and not any(x in (".","..") for x in repo.split("/")),"Invalid GitHub repo")
    tools.need(re.fullmatch(r"[A-Za-z0-9_./-]+",branch) and not branch.startswith("-") and ".." not in branch and not branch.endswith("/"),"Invalid branch")
    git("check-ref-format","refs/heads/"+branch)

def configure(root,id,repo,branch):
    valid(repo,branch); folder=tools.path_for(root,id); spec=tools.check(folder)
    spec["upstream"]={"repository":repo,"branch":branch,"commit":None}
    tools.write(folder/"plugin.json",spec)

def remote_head(spec):
    upstream=spec["upstream"];repo,branch=upstream["repository"],upstream["branch"];valid(repo,branch)
    value=git("ls-remote","--exit-code","https://github.com/"+repo+".git","refs/heads/"+branch).decode().strip().split()
    tools.need(len(value)==2 and re.fullmatch(r"[0-9a-f]{40}",value[0]) and value[1]=="refs/heads/"+branch,"Unexpected remote ref")
    return value[0]

def stage(root,id,destination):
    folder=tools.path_for(root,id);spec=tools.check(folder);up=spec.get("upstream")
    tools.need(isinstance(up,dict),"No upstream configured")
    destination=destination.resolve();tools.need(root.resolve() not in destination.parents and destination!=root.resolve(),"Snapshot must be outside plugin source tree")
    target=remote_head(spec);out=destination/id/target
    tools.need(not out.exists(),"Snapshot already staged")
    out.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out.parent,prefix=".upstream-") as temp:
        temp=Path(temp);repo=temp/"repo";repo.mkdir()
        git("init","-q",cwd=repo)
        git("fetch","--depth=1","--no-tags","https://github.com/"+up["repository"]+".git","refs/heads/"+up["branch"],cwd=repo)
        actual=git("rev-parse","FETCH_HEAD",cwd=repo).decode().strip()
        tools.need(actual==target,"Upstream moved during fetch; retry")
        tar=temp/"source.tar"
        with tar.open("wb") as handle:subprocess.run(["git","-C",str(repo),"archive",actual],stdout=handle,check=True)
        payload=temp/"snapshot";payload.mkdir()
        with tarfile.open(tar) as archive:
            members=archive.getmembers()
            tools.need(len(members)<=100000 and sum(m.size for m in members)<=2*1024**3,"Snapshot exceeds limits")
            for m in members:
                path=Path(m.name);tools.need(not path.is_absolute() and ".." not in path.parts and (m.isfile() or m.isdir()),"Unsafe upstream entry")
            archive.extractall(payload,filter="data")
        with tar.open("rb") as handle: archive_hash=hashlib.file_digest(handle,"sha256").hexdigest()
        tools.need(not (payload/"_ysuite_upstream.json").exists(),"Reserved metadata filename")
        tools.write(payload/"_ysuite_upstream.json",{"plugin":id,"repository":up["repository"],"branch":up["branch"],"commit":actual,
            "previousCommit":up.get("commit"),"archiveSha256":archive_hash})
        payload.rename(out)
    # Record staged revision, not a claim that upstream business changes are merged.
    spec["upstream"]["commit"]=target;tools.write(folder/"plugin.json",spec)
    return str(out)

def map_file(root,id,upstream_path,local_path):
    from upstream_candidate import relative
    folder=tools.path_for(root,id);spec=tools.check(folder);up=spec.get("upstream");tools.need(isinstance(up,dict),"No upstream configured")
    relative(folder,upstream_path);local=relative(folder,local_path);tools.need(local.is_file(),"Local source must exist")
    mapping=up.setdefault("fileMap",{});tools.need(local_path not in mapping.values() or mapping.get(upstream_path)==local_path,"Duplicate local mapping")
    mapping[upstream_path]=local_path;tools.write(folder/"plugin.json",spec)

def sync_all(root,destination):
    rows=[];destination=destination.resolve();tools.need(not destination.is_relative_to(root.resolve()),"Unsafe sync destination")
    destination.mkdir(parents=True,exist_ok=True)
    for spec in tools.discover(root):
        if not spec["enabled"] or not spec.get("upstream"):continue
        try:
            head=remote_head(spec);previous=spec["upstream"].get("commit")
            if head==previous:rows.append({"id":spec["id"],"status":"UNCHANGED","head":head});continue
            path=Path(stage(root,spec['id'],destination/'snapshots'))
            rows.append({"id":spec["id"],"status":"STAGED_NOT_MERGED","head":path.name,"previous":previous})
            # A persistent previous snapshot enables conflict-aware proposals for explicitly mapped files.
            if previous and (destination/'snapshots'/spec['id']/previous).is_dir():
                from upstream_candidate import candidate
                candidate(root,spec['id'],destination/'snapshots'/spec['id']/previous,path,destination/'candidates'/spec['id']/path.name)
        except Exception as e:rows.append({"id":spec["id"],"status":"ERROR","error":type(e).__name__})
    tools.write(destination/'sync-report.json',rows);return rows

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--root",type=Path,default=tools.HERE/"plugins")
    subs=p.add_subparsers(dest="action",required=True)
    x=subs.add_parser("configure");x.add_argument("id");x.add_argument("repo");x.add_argument("branch")
    x=subs.add_parser("stage");x.add_argument("id");x.add_argument("destination",type=Path)
    subs.add_parser("check")
    x=subs.add_parser("map-file");x.add_argument("id");x.add_argument("upstream_path");x.add_argument("local_path")
    x=subs.add_parser("sync-all");x.add_argument("destination",type=Path)
    a=p.parse_args();root=a.root.resolve()
    if a.action=="configure":configure(root,a.id,a.repo,a.branch)
    elif a.action=="stage":print(stage(root,a.id,a.destination))
    elif a.action=="map-file":map_file(root,a.id,a.upstream_path,a.local_path)
    elif a.action=="sync-all":
        rows=sync_all(root,a.destination);print(json.dumps(rows,indent=2))
        if any(r["status"]=="ERROR" for r in rows):raise SystemExit(1)
    else:
        rows=[]
        for spec in tools.discover(root):
            if not spec.get("upstream"):continue
            try:
                head=remote_head(spec);rows.append({"id":spec["id"],"head":head,"staged":spec["upstream"].get("commit"),"changed":head!=spec["upstream"].get("commit")})
            except Exception as e:rows.append({"id":spec["id"],"error":type(e).__name__})
        print(json.dumps(rows,indent=2))
        if any("error" in r for r in rows):raise SystemExit(1)
if __name__=="__main__":main()
