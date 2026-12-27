#!/usr/bin/env python3
"""Review mapped upstream changes with a real three-way merge; never overwrite working sources."""
import argparse, hashlib, json, shutil, subprocess, tempfile
from pathlib import Path
import tools


def relative(root, name):
    p=Path(name);tools.need(isinstance(name,str) and not p.is_absolute() and '..' not in p.parts and p.parts,'Unsafe path')
    f=root/p;tools.need(f.resolve().is_relative_to(root.resolve()) and not any(x.is_symlink() for x in [f,*f.parents] if x!=root and x.is_relative_to(root)), 'Unsafe symlink')
    return f


def inventory(root):
    result={}
    for path in root.rglob('*'):
        if path.is_symlink():raise ValueError('Symlink in snapshot')
        if path.is_file() and path.name!='_ysuite_upstream.json':
            with path.open('rb') as f:result[path.relative_to(root).as_posix()]=hashlib.file_digest(f,'sha256').hexdigest()
    return result


def candidate(root, plugin, base, head, output):
    project=tools.path_for(root,plugin);spec=tools.check(project);up=spec.get('upstream');tools.need(isinstance(up,dict),'No upstream configured')
    base=base.resolve();head=head.resolve();output=output.resolve()
    tools.need(not output.exists() and not output.is_relative_to(root.resolve()) and not output.is_relative_to(base) and not output.is_relative_to(head),'Unsafe candidate path')
    before=tools.read(base/'_ysuite_upstream.json');after=tools.read(head/'_ysuite_upstream.json')
    for metadata in (before,after):
        tools.need(metadata['plugin']==plugin and metadata['repository']==up['repository'] and metadata['branch']==up['branch'],'Snapshot provenance mismatch')
    tools.need(after.get('previousCommit')==before['commit'],'Snapshots do not form a staged revision pair')
    mapping=up.get('fileMap',{});tools.need(isinstance(mapping,dict) and len(set(mapping.values()))==len(mapping),'Duplicate local mapping')
    a,b=inventory(base),inventory(head);changed=sorted(k for k in a.keys()|b.keys() if a.get(k)!=b.get(k))
    results=[];output.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent,prefix='.candidate-') as tmp:
        stage=Path(tmp)/'review';stage.mkdir()
        for name in changed:
            dest=mapping.get(name)
            if not dest:results.append({'upstream':name,'status':'UNMAPPED_REVIEW'});continue
            lp=relative(project,dest);bp=relative(base,name);hp=relative(head,name)
            row={'upstream':name,'local':dest}
            if not all(p.is_file() and p.stat().st_size<=4*1024*1024 for p in (lp,bp,hp)):
                results.append({**row,'status':'ADD_DELETE_OR_LARGE_REVIEW'});continue
            data=[p.read_bytes() for p in (lp,bp,hp)]
            try:
                for payload in data:
                    tools.need(b'\x00' not in payload,'Binary');payload.decode('utf-8')
            except (ValueError,UnicodeError):results.append({**row,'status':'BINARY_REVIEW'});continue
            result=subprocess.run(['git','merge-file','-p','-L','suite-local','-L','upstream-base','-L','upstream-next',str(lp),str(bp),str(hp)],capture_output=True)
            if result.returncode not in range(0,128):raise RuntimeError('Three-way merge failed')
            target=relative(stage/'files',dest);target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(result.stdout)
            results.append({**row,'status':'CLEAN_CANDIDATE' if result.returncode==0 else 'CONFLICT','localSha256':hashlib.sha256(data[0]).hexdigest()})
        tools.write(stage/'report.json',{'plugin':plugin,'base':before['commit'],'head':after['commit'],'changes':results,'applied':False})
        stage.rename(output)
    return output


def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('plugin');p.add_argument('base',type=Path);p.add_argument('head',type=Path);p.add_argument('output',type=Path);p.add_argument('--root',type=Path,default=tools.HERE/'plugins');a=p.parse_args();print(candidate(a.root,a.plugin,a.base,a.head,a.output))
if __name__=='__main__':main()
