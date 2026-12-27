import tempfile, unittest, importlib.util
from pathlib import Path
spec=importlib.util.spec_from_file_location("tool",Path(__file__).resolve().parents[1]/"tools.py")
tool=importlib.util.module_from_spec(spec);spec.loader.exec_module(tool)
class Projects(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.root=Path(self.tmp.name)/"plugins"
    def create(self,name="alpha",package="example.alpha"):
        tool.create(self.root,name,"Alpha",package,["ROOT"])
    def test_new_dual_sdk_and_native_service(self):
        self.create();spec=tool.discover(self.root)[0]
        self.assertEqual(spec["common"],tool.COMMON);self.assertEqual(spec["suiteSdk"],tool.SDK)
        self.assertTrue((self.root/"alpha/app/src/main/java/example/alpha/PluginService.java").is_file())
    def test_reject_duplicate_and_invalid(self):
        self.create()
        for id,pkg in [("second","example.alpha"),("../x","example.x")]:
            with self.assertRaises(ValueError):self.create(id,pkg)
    def test_disabled_excluded_from_plan(self):
        self.create();tool.set_enabled(self.root,"alpha",False);self.assertEqual(tool.plan(self.root),[])
        tool.set_enabled(self.root,"alpha",True);self.assertEqual(tool.plan(self.root),["alpha"])
    def test_archive_restore(self):
        self.create();archive=self.root.parent/"archive";tool.archive(self.root,"alpha",archive)
        self.assertEqual(tool.discover(self.root),[]);tool.restore(self.root,archive,"alpha")
        self.assertEqual(tool.plan(self.root),["alpha"])
    def test_sdk_drift_rejected(self):
        self.create();gradle=self.root/"alpha/app/build.gradle";gradle.write_text(gradle.read_text().replace("com.yagay.ysuite:plugin-sdk:1.0.0-alpha.1","unrelated"))
        with self.assertRaises(ValueError):tool.discover(self.root)
    def test_direct_permission_rejected(self):
        self.create();manifest=self.root/"alpha/app/src/main/AndroidManifest.xml";manifest.write_text(manifest.read_text().replace("<application",'<uses-permission android:name="android.permission.INTERNET"/><application',1))
        with self.assertRaises(ValueError):tool.discover(self.root)
    def test_original_package_identity_and_retired_package_suffix(self):
        for package in ("example.alpha.suitepreview", "example.alpha.preview"):
            with self.assertRaises(ValueError): self.create("alpha",package)
        self.create()
        path=self.root/"alpha/plugin.json"
        spec=tool.read(path);spec["originalPackage"]="example.original";tool.write(path,spec)
        with self.assertRaises(ValueError):tool.check(path.parent)
        spec["package"]="example.original";tool.write(path,spec)
        self.assertEqual(tool.check(path.parent)["package"],"example.original")
    def test_incremental_planning(self):
        self.create();self.create("beta","example.beta")
        self.assertEqual(tool.plan(self.root,["rebuild/plugins/beta/app/build.gradle"]),["beta"])
        self.assertEqual(tool.plan(self.root,["rebuild/plugin-sdk/build.gradle"]),["alpha","beta"])
if __name__=="__main__":unittest.main()
