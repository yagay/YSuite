import tempfile
import unittest
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import plugin_manager as p

class PluginTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.root=Path(self.tmp.name)
    def tearDown(self):
        self.tmp.cleanup()
    def create(self,id,profile="standard",scopes=()):
        return p.create(self.root,id,"Example "+id,"com.example."+id.replace("-",""),profile,scopes)
    def test_profiles(self):
        for profile in p.PROFILES:
            path=self.create("example-"+profile,profile,["com.example.target"] if profile=="hook" else [])
            self.assertEqual(p.check(path)["profile"],profile)
            self.assertIn("extends YSafeActivity",next((path/"app/src/main/java").rglob("MainActivity.java")).read_text())
            self.assertEqual((path/"app/src/main/resources/META-INF/xposed/java_init.list").exists(),profile=="hook")
        self.assertEqual(len(p.inventory(self.root)),len(p.PROFILES))
    def test_new_managed_plugins_use_common_launcher_opt_in(self):
        path=self.create("new-plugin")
        cfg=p.tomllib.loads((path/"ycommon.toml").read_text())
        self.assertFalse(cfg["plugin"]["launcherIcons"])
        manifest=(path/"app/src/main/AndroidManifest.xml").read_text()
        self.assertNotIn("android.intent.category.LAUNCHER",manifest)
        self.assertNotIn("PluginLauncher",manifest)

    def test_matrix(self):
        self.create("one");self.create("two")
        matrix,fixture=p.select(self.root,["plugins/one/app/foo"])
        self.assertEqual([x["id"] for x in matrix["include"]],["one"])
        self.assertFalse(fixture)
        self.assertEqual(p.select(self.root,["plugin-host/build.gradle.kts"])[0]["include"],[])
        self.assertTrue(p.select(self.root,["templates/plugin/README.md"])[1])
        self.assertEqual(len(p.select(self.root,None,"two")[0]["include"]),1)
    def test_reject_existing_and_scope(self):
        self.create("one")
        with self.assertRaises(ValueError):self.create("one")
        with self.assertRaises(ValueError):self.create("bad","hook")
        with self.assertRaises(ValueError):p.create(self.root,"../bad","Bad","com.example.bad","standard",[])
    def test_pin_drift(self):
        path=self.create("one")
        file=path/"ycommon.toml";file.write_text(file.read_text().replace(p.check(path)["common"]["version"],"0.1.0"))
        with self.assertRaises(ValueError):p.check(path)
if __name__=="__main__":unittest.main()
