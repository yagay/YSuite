#!/usr/bin/env python3
"""Track and safely merge upstream projects into independent YSuite plugins."""
import argparse
import datetime as dt
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

from plugin_manager import ROOT, ID, SHA, folder, require, check

REPO = r"[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}"
ZERO = "0"*40

def git(root, *args, env=None, data=None, ok=True):
    result = subprocess.run(["git", "-c", "core.hooksPath=/dev/null", *map(str,args)], cwd=root,
                            input=data, text=True, capture_output=True, env=env)
    if ok and result.returncode:
        raise ValueError(f"git {args[0]} failed: {result.stderr[-4000:]}")
    return result

def out(root,*args,**kwargs):
    return git(root,*args,**kwargs).stdout.strip()

def valid_repo(repo):
    require(isinstance(repo,str) and re.fullmatch(REPO,repo) and not repo.endswith(("/.","/..")), "Expected GitHub owner/repository")
    return repo

def valid_branch(root, branch):
    require(isinstance(branch,str) and 0<len(branch)<=200 and not branch.startswith("-"), "Invalid upstream branch")
    require(git(root,"check-ref-format","refs/heads/"+branch,ok=False).returncode==0,"Invalid upstream branch")
    return branch

def config_path(root, plugin):
    folder(root,plugin)
    p=root/"upstreams"/(plugin+".json")
    require(not p.is_symlink() and not p.parent.is_symlink(),"Upstream metadata cannot be a symlink")
    return p

def validate(root, spec, plugin):
    require(spec["schema"]==1 and spec["id"]==plugin,"Invalid upstream metadata")
    valid_repo(spec["repository"]); valid_branch(root,spec["branch"])
    valid_repo(spec["importRepository"])
    for key in ("importCommit","mergedCommit"):
        require(re.fullmatch(SHA,spec[key]),"Invalid "+key)
    require(type(spec["enabled"]) is bool,"Invalid enabled")
    require(type(spec["intervalHours"]) is int and 1<=spec["intervalHours"]<=168,"Interval must be 1–168 hours")
    return spec

def load(root,plugin):
    return validate(root,json.loads(config_path(root,plugin).read_text()),plugin)

def save(root,spec):
    path=config_path(root,spec["id"])
    path.parent.mkdir(exist_ok=True)
    path.write_text(json.dumps(spec,indent=2,ensure_ascii=False)+"\n",encoding="utf-8")

def discover(repo):
    valid_repo(repo)
    request=urllib.request.Request("https://api.github.com/repos/"+repo,headers={"Accept":"application/vnd.github+json","User-Agent":"YSuite-upstream-manager"})
    with urllib.request.urlopen(request,timeout=20) as response:
        data=json.loads(response.read(1024*1024+1))
    upstream=data.get("parent") if data.get("fork") else data
    require(isinstance(upstream,dict),"Fork upstream missing; provide repository explicitly")
    return {"repository":valid_repo(upstream["full_name"]),"branch":upstream["default_branch"],"fork":bool(data.get("fork"))}

def fetch(root,repo,branch):
    valid_repo(repo);valid_branch(root,branch)
    out(root,"fetch","--no-tags","--no-recurse-submodules","https://github.com/"+repo+".git","refs/heads/"+branch)
    return out(root,"rev-parse","FETCH_HEAD^{commit}")

def ancestor(root,a,b):
    return git(root,"merge-base","--is-ancestor",a,b,ok=False).returncode==0

def import_commit(root,plugin):
    # Full-history git subtree add emits provenance. Do not guess from another plugin.
    marker="git-subtree-dir: plugins/"+plugin
    raw=out(root,"log","HEAD","--format=%B%x00","--fixed-strings","--grep="+marker)
    for message in raw.split("\0"):
        if marker not in message.splitlines(): continue
        match=re.search(r"^git-subtree-split: ("+SHA+r")$",message,re.M)
        if match and ancestor(root,match[1],"HEAD"):
            return match[1]
    raise ValueError("No full-history subtree import found for "+plugin)

def track(root,plugin,import_repo,repo,branch,interval,enabled=True,fetcher=fetch):
    require(folder(root,plugin).is_dir(),"Plugin directory missing")
    require(not config_path(root,plugin).exists(),"Already tracked; use switch or configure")
    origin=import_commit(root,plugin)
    tip=fetcher(root,repo,branch)
    baseline=out(root,"merge-base",origin,tip)
    require(re.fullmatch(SHA,baseline),"No shared upstream history")
    spec=validate(root,dict(schema=1,id=plugin,importRepository=valid_repo(import_repo),importCommit=origin,
                    repository=repo,branch=branch,mergedCommit=baseline,intervalHours=interval,enabled=enabled),plugin)
    save(root,spec)
    return spec

def tracked(root):
    return [load(root,p.stem) for p in sorted((root/"upstreams").glob("*.json"))]

def plan(root,plugin=None,scheduled=False,hour=None):
    specs=tracked(root)
    if plugin:
        require(any(s["id"]==plugin for s in specs),"Plugin is not tracked")
    if hour is None:hour=int(dt.datetime.now(dt.timezone.utc).timestamp()//3600)
    return {"include":[{"id":s["id"]} for s in specs if (not plugin or s["id"]==plugin)
                       and (s["enabled"] or (plugin and not scheduled))
                       and (not scheduled or hour%s["intervalHours"]==0)]}

def status(root,spec,fetcher=fetch):
    tip=fetcher(root,spec["repository"],spec["branch"])
    old=spec["mergedCommit"]
    require(ancestor(root,old,tip),"Upstream history diverged or was force-pushed; review baseline manually")
    count=int(out(root,"rev-list","--count",old+".."+tip))
    return tip,count

def merge_tree(root,local,base,tip):
    # Exact per-plugin merge base: unrelated plugins may share the same upstream.
    # Synthetic commit never appears in the published history.
    local_commit=out(root,"commit-tree",local,"-p",base,"-m","YSuite temporary subtree merge")
    result=git(root,"merge-tree","--write-tree",local_commit,tip,ok=False)
    if result.returncode:
        raise ValueError("Upstream merge conflict (no working tree changes): "+json.dumps(result.stdout[-12000:]+result.stderr[-2000:]))
    tree=result.stdout.splitlines()[0]
    require(re.fullmatch(SHA,tree),"Invalid merge tree")
    return tree

def build_commit(root,plugin,head,tree,next_spec,tip,message):
    prefix="plugins/"+plugin
    with tempfile.TemporaryDirectory(prefix="ysuite-index-") as temp:
        env=dict(os.environ,GIT_INDEX_FILE=str(Path(temp)/"index"))
        out(root,"read-tree",head,env=env)
        out(root,"rm","-r","--cached","--ignore-unmatch","--",prefix,env=env)
        out(root,"read-tree","--prefix="+prefix+"/",tree,env=env)
        encoded=json.dumps(next_spec,indent=2,ensure_ascii=False)+"\n"
        blob=out(root,"hash-object","-w","--stdin",data=encoded)
        metadata="upstreams/"+plugin+".json"
        out(root,"update-index","--add","--cacheinfo","100644,"+blob+","+metadata,env=env)
        full=out(root,"write-tree",env=env)
    # All changes must stay inside target subtree and its tracking descriptor.
    paths=out(root,"diff","--name-only","-z",head,full).split("\0")
    require(all(not p or p.startswith(prefix+"/") or p==metadata for p in paths),"Unexpected changes outside plugin")
    args=["commit-tree",full,"-p",head]
    if tip and tip!=head:args.extend(["-p",tip])
    args.extend(["-m",message])
    return out(root,*args)

def sync(root,plugin,execute=False,bundle=None,fetcher=fetch):
    spec=load(root,plugin)
    head=out(root,"rev-parse","HEAD")
    # Metadata and local features must be committed so the candidate is reproducible.
    require(not out(root,"status","--porcelain"),"Commit or stash all changes before syncing")
    require(ancestor(root,spec["mergedCommit"],head),"Tracked baseline not in repository history; preserve merge parents")
    tip,count=status(root,spec,fetcher)
    result={"id":plugin,"base":head,"previous":spec["mergedCommit"],"tip":tip,"commits":count,"changed":False}
    if count==0:return result
    if not execute:return result|{"available":True}
    branch="upstream-sync/"+plugin
    require(not out(root,"branch","--list",branch),"Local sync branch exists; review or remove it first")
    local=out(root,"rev-parse",head+":plugins/"+plugin)
    merged=merge_tree(root,local,spec["mergedCommit"],tip)
    next_spec=dict(spec,mergedCommit=tip,lastMergedAt=dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"))
    commit=build_commit(root,plugin,head,merged,next_spec,tip,
                        f"Sync upstream {plugin} to {tip[:12]}\n\nYSuite-Upstream: {plugin}\nPrevious: {spec['mergedCommit']}\nUpstream: {tip}")
    out(root,"update-ref","refs/heads/"+branch,commit,ZERO)
    if bundle:
        out(root,"bundle","create",str(bundle.resolve()),"refs/heads/"+branch,"^"+head)
    descriptor=git(root,"show",commit+":plugins/"+plugin+"/plugin.json",ok=False)
    was_managed=git(root,"show",head+":plugins/"+plugin+"/plugin.json",ok=False).returncode==0
    require(not was_managed or descriptor.returncode==0,"Registered plugin descriptor removed by upstream; review local branch")
    managed=descriptor.returncode==0
    common=""
    if managed:
        # Never execute incoming code to obtain the SDK pin.
        common=json.loads(descriptor.stdout)["common"]["commit"]
        require(re.fullmatch(SHA,common),"Invalid SDK pin in merged descriptor")
    return result|{"changed":True,"branch":branch,"commit":commit,"managed":managed,"common":common}

def rollback(root,plugin,commit):
    require(re.fullmatch(SHA,commit),"Use full sync commit SHA")
    require(not out(root,"status","--porcelain"),"Clean working tree required")
    head=out(root,"rev-parse","HEAD")
    require(ancestor(root,commit,head),"Sync commit not in current history")
    require("YSuite-Upstream: "+plugin in out(root,"show","-s","--format=%B",commit).splitlines(),"Not a sync commit for this plugin")
    current=load(root,plugin)
    path="upstreams/"+plugin+".json"
    after=json.loads(out(root,"show",commit+":"+path))
    before=json.loads(out(root,"show",commit+"^1:"+path))
    require(current["mergedCommit"]==after["mergedCommit"],"A newer upstream sync exists; revert in reverse order")
    # A separate commit restores the exact previous source delta while preserving later custom changes.
    # Construct synthetic base/tip commits to merge the inverse change with the same per-plugin merge routine.
    prefix="plugins/"+plugin
    old_tree=out(root,"rev-parse",commit+"^1:"+prefix)
    after_tree=out(root,"rev-parse",commit+":"+prefix)
    local_tree=out(root,"rev-parse",head+":"+prefix)
    base=out(root,"commit-tree",after_tree,"-m","Temporary rollback base")
    tip=out(root,"commit-tree",old_tree,"-p",base,"-m","Temporary rollback target")
    merged=merge_tree(root,local_tree,base,tip)
    next_spec=dict(current,mergedCommit=before["mergedCommit"])
    next_spec.pop("lastMergedAt",None)
    new=build_commit(root,plugin,head,merged,next_spec,None,"Rollback upstream sync "+plugin+" "+commit[:12])
    branch="upstream-rollback/"+plugin
    out(root,"update-ref","refs/heads/"+branch,new,ZERO)
    return {"branch":branch,"commit":new}

def emit(value,output=None):
    print(json.dumps(value,ensure_ascii=False,indent=2))
    if output:
        with output.open("a") as f:
            for k,v in value.items():
                val=json.dumps(v,separators=(",",":")) if isinstance(v,(dict,list,bool)) else str(v)
                require("\n" not in val and "\r" not in val,"Invalid workflow output")
                f.write(f"{k}={val}\n")

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("--root",type=Path,default=ROOT)
    sub=p.add_subparsers(dest="action",required=True)
    q=sub.add_parser("discover");q.add_argument("repository")
    q=sub.add_parser("track");q.add_argument("id");q.add_argument("import_repository");q.add_argument("--repository");q.add_argument("--branch");q.add_argument("--interval-hours",type=int,default=24);q.add_argument("--paused",action="store_true")
    sub.add_parser("list")
    q=sub.add_parser("plan");q.add_argument("--plugin");q.add_argument("--scheduled",action="store_true");q.add_argument("--github-output",type=Path)
    q=sub.add_parser("status");q.add_argument("id",nargs="?")
    q=sub.add_parser("sync");q.add_argument("id");q.add_argument("--execute",action="store_true");q.add_argument("--bundle",type=Path);q.add_argument("--github-output",type=Path)
    q=sub.add_parser("sync-all");q.add_argument("--execute",action="store_true")
    q=sub.add_parser("switch");q.add_argument("id");q.add_argument("repository");q.add_argument("branch")
    q=sub.add_parser("configure");q.add_argument("id");q.add_argument("--interval-hours",type=int);q.add_argument("--enabled",choices=("true","false"))
    q=sub.add_parser("log");q.add_argument("id")
    q=sub.add_parser("rollback");q.add_argument("id");q.add_argument("commit")
    a=p.parse_args();root=a.root.resolve()
    if a.action=="discover":emit(discover(a.repository))
    elif a.action=="track":
        require(bool(a.repository)==bool(a.branch),"Specify both --repository and --branch, or neither")
        remote={"repository":a.repository,"branch":a.branch} if a.repository else discover(a.import_repository)
        emit(track(root,a.id,a.import_repository,remote["repository"],remote["branch"],a.interval_hours,not a.paused))
    elif a.action=="list":emit(tracked(root))
    elif a.action=="plan":
        matrix=plan(root,a.plugin,a.scheduled);emit({"matrix":matrix,"count":len(matrix["include"])},a.github_output)
    elif a.action=="status":
        for spec in ([load(root,a.id)] if a.id else tracked(root)):
            tip,count=status(root,spec);emit({"id":spec["id"],"tip":tip,"commits":count})
    elif a.action=="sync":emit(sync(root,a.id,a.execute,a.bundle),a.github_output)
    elif a.action=="sync-all":
        failed=[]
        for spec in tracked(root):
            if not spec["enabled"]:continue
            try:emit(sync(root,spec["id"],a.execute))
            except ValueError as e:failed.append(spec["id"]);print(str(e),file=sys.stderr)
        require(not failed,"Failed plugins: "+", ".join(failed))
    elif a.action=="switch":
        spec=load(root,a.id);next_spec=dict(spec,repository=valid_repo(a.repository),branch=valid_branch(root,a.branch))
        status(root,next_spec);save(root,next_spec);emit(next_spec)
    elif a.action=="configure":
        spec=load(root,a.id)
        if a.interval_hours is not None:spec["intervalHours"]=a.interval_hours
        if a.enabled is not None:spec["enabled"]=a.enabled=="true"
        validate(root,spec,a.id);save(root,spec);emit(spec)
    elif a.action=="log":
        spec=load(root,a.id)
        print(out(root,"log","--format=%h %s","-n","50",spec["mergedCommit"]))
    elif a.action=="rollback":emit(rollback(root,a.id,a.commit))

if __name__=="__main__":
    try:main()
    except (ValueError,KeyError,OSError,subprocess.SubprocessError) as exc:sys.exit(str(exc))
