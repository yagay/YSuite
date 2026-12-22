import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import upstream_manager as u
from plugin_manager import import_subtree

def g(root,*args):
    result=subprocess.run(["git",*args],cwd=root,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
    if result.returncode:raise AssertionError(result.stdout)
    return result.stdout.strip()

def init(root):
    root.mkdir()
    g(root,"init","-b","main")
    g(root,"config","user.email","test@example.invalid")
    g(root,"config","user.name","test")

def commit(root,path,text):
    p=root/path;p.parent.mkdir(exist_ok=True,parents=True);p.write_text(text)
    g(root,"add",path);g(root,"commit","-m","Update "+path)
    return g(root,"rev-parse","HEAD")

class UpstreamTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        base=Path(self.tmp.name)
        self.up=base/"up";self.repo=base/"suite";self.bundle=base/"candidate.bundle"
        init(self.up);init(self.repo)
        self.initial=commit(self.up,"shared.txt","base\n")
        commit(self.repo,"README.md","Manager\n")
        g(self.repo,"fetch",str(self.up),"main")
        import_subtree(self.repo,"demo","FETCH_HEAD")
        self.spec=u.track(self.repo,"demo","example/fork","example/upstream","main",24,fetcher=self.fetch)
        self.assertEqual(self.spec["mergedCommit"],self.initial)
        g(self.repo,"add","upstreams/demo.json");g(self.repo,"commit","-m","Track")
    def tearDown(self):self.tmp.cleanup()
    def fetch(self,root,repo,branch):
        g(root,"fetch","--no-tags",str(self.up),branch)
        return g(root,"rev-parse","FETCH_HEAD")
    def test_sync_preserves_changes_and_history_and_bundle(self):
        local=commit(self.repo,"plugins/demo/local.txt","custom\n")
        tip=commit(self.up,"shared.txt","updated\n")
        result=u.sync(self.repo,"demo",True,self.bundle,fetcher=self.fetch)
        self.assertTrue(result["changed"]);self.assertEqual(result["tip"],tip)
        self.assertEqual(g(self.repo,"rev-parse","HEAD"),local)
        self.assertEqual(g(self.repo,"status","--porcelain"),"")
        self.assertEqual(g(self.repo,"show",result["commit"]+":plugins/demo/local.txt"),"custom")
        self.assertEqual(g(self.repo,"show",result["commit"]+":plugins/demo/shared.txt"),"updated")
        self.assertEqual(g(self.repo,"rev-parse",result["commit"]+"^2"),tip)
        self.assertTrue(self.bundle.stat().st_size>0)
        g(self.repo,"bundle","verify",str(self.bundle))
        g(self.repo,"merge","--ff-only",result["branch"])
        g(self.repo,"branch","-d",result["branch"])
        self.assertFalse(u.sync(self.repo,"demo",True,fetcher=self.fetch)["changed"])
        rollback=u.rollback(self.repo,"demo",result["commit"])
        self.assertEqual(g(self.repo,"show",rollback["commit"]+":plugins/demo/shared.txt"),"base")
        self.assertEqual(g(self.repo,"show",rollback["commit"]+":plugins/demo/local.txt"),"custom")
    def test_conflict_leaves_head_and_worktree_unchanged(self):
        head=commit(self.repo,"plugins/demo/shared.txt","local edit\n")
        commit(self.up,"shared.txt","upstream edit\n")
        with self.assertRaisesRegex(ValueError,"merge conflict"):
            u.sync(self.repo,"demo",True,fetcher=self.fetch)
        self.assertEqual(g(self.repo,"rev-parse","HEAD"),head)
        self.assertEqual(g(self.repo,"status","--porcelain"),"")
        self.assertEqual(g(self.repo,"branch","--list","upstream-sync/demo"),"")
    def test_preview_and_rewritten_upstream(self):
        commit(self.up,"extra.txt","new\n")
        self.assertTrue(u.sync(self.repo,"demo",fetcher=self.fetch)["available"])
        self.assertEqual(g(self.repo,"branch","--list","upstream-sync/demo"),"")
        g(self.up,"checkout","--orphan","rewrite")
        g(self.up,"rm","-rf",".")
        commit(self.up,"new.txt","unrelated\n")
        g(self.up,"branch","-f","main","HEAD")
        with self.assertRaisesRegex(ValueError,"diverged"):
            u.status(self.repo,self.spec,self.fetch)
    def test_schedule_and_disabled(self):
        self.assertEqual(u.plan(self.repo,scheduled=True,hour=24)["include"],[{"id":"demo"}])
        self.assertEqual(u.plan(self.repo,scheduled=True,hour=25)["include"],[])
        u.save(self.repo,dict(self.spec,enabled=False))
        self.assertEqual(u.plan(self.repo)["include"],[])
        self.assertEqual(u.plan(self.repo,"demo")["include"],[{"id":"demo"}])
    def test_fork_local_commits_and_shared_baseline(self):
        fork=Path(self.tmp.name)/"fork"
        g(self.repo,"clone",str(self.up),str(fork))
        g(fork,"config","user.email","test@example.invalid")
        g(fork,"config","user.name","test")
        fork_tip=commit(fork,"fork-only.txt","retain me\n")
        g(self.repo,"fetch",str(fork),"main")
        import_subtree(self.repo,"forked","FETCH_HEAD")
        spec=u.track(self.repo,"forked","example/fork","example/upstream","main",12,fetcher=self.fetch)
        self.assertEqual(spec["importCommit"],fork_tip)
        self.assertEqual(spec["mergedCommit"],self.initial)
        g(self.repo,"add","upstreams/forked.json");g(self.repo,"commit","-m","Track forked")
        commit(self.up,"upstream-only.txt","new change\n")
        synced=u.sync(self.repo,"forked",True,fetcher=self.fetch)
        self.assertEqual(g(self.repo,"show",synced["commit"]+":plugins/forked/fork-only.txt"),"retain me")
        self.assertEqual(g(self.repo,"show",synced["commit"]+":plugins/forked/upstream-only.txt"),"new change")
        with self.assertRaisesRegex(ValueError,"branch exists"):
            u.sync(self.repo,"forked",True,fetcher=self.fetch)
    def test_two_plugins_same_upstream(self):
        g(self.repo,"fetch",str(self.up),"main")
        import_subtree(self.repo,"second","FETCH_HEAD")
        u.track(self.repo,"second","example/fork","example/upstream","main",24,fetcher=self.fetch)
        g(self.repo,"add","upstreams/second.json");g(self.repo,"commit","-m","Track second")
        commit(self.up,"shared.txt","new\n")
        first=u.sync(self.repo,"demo",True,fetcher=self.fetch)
        g(self.repo,"merge","--ff-only",first["branch"])
        second=u.sync(self.repo,"second",True,fetcher=self.fetch)
        self.assertEqual(g(self.repo,"show",second["commit"]+":plugins/second/shared.txt"),"new")
        self.assertEqual(g(self.repo,"show",second["commit"]+":plugins/demo/shared.txt"),"new")
if __name__=="__main__":unittest.main()
