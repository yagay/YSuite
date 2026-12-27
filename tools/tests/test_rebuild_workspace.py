import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

HERE = Path(__file__).resolve()
spec = importlib.util.spec_from_file_location("workspace", HERE.parents[1] / "rebuild_workspace.py")
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

def commit(repo, files):
    repo.mkdir()
    subprocess.run(["git", "init", "-q", str(repo)], check=True)
    for relative, content in files.items():
        p = repo / relative
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content)
    subprocess.run(["git", "-C", str(repo), "add", "."], check=True)
    subprocess.run(["git", "-C", str(repo), "-c", "user.name=fixture", "-c",
                    "user.email=fixture@example.invalid", "commit", "-qm", "fixture"], check=True)

class WorkspaceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.suite = self.root / "suite"
        self.common = self.root / "common"
        self.plugins = self.root / "plugins"
        commit(self.suite, {
            "config/features.toml": '''
[[feature]]
id = "sample"
name = "Sample"
project_dir = "apps/Sample/feature"
standalone_package = "example.sample"
entry_activity = "example.sample.Main"
runtime = "example.sample.Runtime"
capabilities = ["ROOT"]
''',
            "apps/Sample/feature/Main.java": "import com.yagay.suite.api.Foo;\n",
            "next/feature/sample/impl/Business.kt": "package example\n"
        })
        commit(self.common, {"common-version.json": json.dumps({
            "apiMajor": 1, "sourceLayout": 2, "version": "1.0.0-rc.2"
        })})
    def stage(self):
        return m.stage(self.suite, "HEAD", self.common, "HEAD", self.plugins)
    def test_stage_preserves_original_and_marks_unported(self):
        s = self.stage()[0]
        self.assertEqual(s["state"], "unported")
        self.assertEqual(s["javaKotlin"], 2)
        self.assertEqual(s["legacyReferences"], 1)
        self.assertEqual(s["common"]["version"], "1.0.0-rc.2")
        self.assertEqual(s["common"]["commit"], m.pin(self.common, "HEAD"))
        self.assertEqual(m.verify(self.plugins), [s])
        self.assertTrue((self.plugins/"sample/source-baseline/next/feature/sample/impl/Business.kt").exists())
    def test_snapshot_never_overwrites(self):
        self.stage()
        with self.assertRaises(ValueError):
            self.stage()
    def test_modified_baseline_is_rejected(self):
        self.stage()
        (self.plugins/"sample/source-baseline/apps/Sample/feature/Main.java").write_text("modified")
        with self.assertRaises(ValueError):
            m.verify(self.plugins)
    def test_duplicate_and_traversal_rejected(self):
        self.stage()
        with self.assertRaises(ValueError):
            m.create(self.plugins, "duplicate", "Duplicate", "EXAMPLE.SAMPLE", self.common, "HEAD")
        with self.assertRaises(ValueError):
            m.create(self.plugins, "../oops", "Oops", "example.oops", self.common, "HEAD")
    def test_create_disable_archive_restore(self):
        self.stage()
        m.create(self.plugins, "new", "New Plugin", "example.new", self.common, "HEAD")
        m.configure(self.plugins, "new", enabled=False)
        self.assertFalse(next(x for x in m.inventory(self.plugins) if x["id"]=="new")["sourceEnabled"])
        archive = self.root / "archive"
        m.remove(self.plugins, "new", archive)
        self.assertEqual(len(m.inventory(self.plugins)), 1)
        m.restore(self.plugins, "new", archive)
        self.assertEqual(len(m.verify(self.plugins)), 2)
        self.assertFalse(archive.exists())
    def test_archive_existing_target_preserved(self):
        self.stage()
        archive = self.root / "archive"
        archive.mkdir()
        with self.assertRaises(ValueError):
            m.remove(self.plugins, "sample", archive)
        self.assertTrue((self.plugins/"sample").is_dir())
    def test_upstream_requires_full_commit(self):
        self.stage()
        with self.assertRaises(ValueError):
            m.configure(self.plugins, "sample", upstream=("owner/repo", "main", "abcd"))
        m.configure(self.plugins, "sample", upstream=("owner/repo", "main", "a"*40))
        self.assertEqual(m.verify(self.plugins)[0]["upstream"]["commit"], "a"*40)

if __name__ == "__main__":
    unittest.main()
