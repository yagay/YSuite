import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

HOST = Path(__file__).resolve().parents[2] / "plugin-host"
SRC = HOST / "src/main/java/com/yagay/ysuite/plugins"
A = "{http://schemas.android.com/apk/res/android}"

class SuiteCapabilityPacks(unittest.TestCase):
    def test_pack_has_only_declarations_and_never_requests_permissions(self):
        path = HOST / "file-capability/src/main/AndroidManifest.xml"
        manifest = ET.parse(path).getroot()
        self.assertEqual([node.tag for node in manifest], ["application"])
        app = manifest.find("application")
        self.assertEqual(app.get(A+"hasCode"), "false")
        self.assertEqual([node.tag for node in app], ["meta-data", "meta-data"])
        self.assertNotIn("file-capability", (HOST / "build.gradle.kts").read_text())

    def test_yfiles_uses_the_original_feature_and_keeps_execution_inside_suite(self):
        page = (SRC / "SuiteFilesCapabilityActivity.kt").read_text()
        self.assertIn("YFilesFeatureScreen(environment = environment, logger = logger)", page)
        self.assertIn("YFilesEnvironmentFactory.createWithoutRoot(", page)
        self.assertIn('implementation(project(":next:feature:yfiles:impl"))', (HOST/"build.gradle.kts").read_text())
        self.assertNotIn("Runtime.getRuntime", page)
        self.assertNotIn("DefaultPlatformServices", page)

    def test_ydownload_reuses_the_original_workspace_and_does_not_load_plugin_code(self):
        page = (SRC / "SuiteDownloadCapabilityActivity.kt").read_text()
        self.assertIn("YDownloadFeatureScreen(environment = environment, logger = logger)", page)
        self.assertIn("YDownloadEnvironmentFactory.create(", page)
        self.assertIn('implementation(project(":next:feature:ydownload:impl"))', (HOST/"build.gradle.kts").read_text())
        self.assertNotIn("DownloadManager", page)
        self.assertNotIn("DefaultPlatformServices", page)

    def test_router_is_internal_and_permissions_belong_to_suite(self):
        manifest = ET.parse(HOST / "src/main/AndroidManifest.xml").getroot()
        matches = [node for node in manifest.findall("application/activity")
                   if node.get(A+"name") == ".SuiteFilesCapabilityActivity"]
        self.assertEqual(len(matches), 1)
        self.assertEqual(matches[0].get(A+"exported"), "false")
        router = (SRC / "SuiteCapabilityPacks.kt").read_text()
        for forbidden in ("createPackageContext", "getLaunchIntentForPackage", "DexClassLoader", "bindService"):
            self.assertNotIn(forbidden, router)
        page = (SRC / "SuiteFilesCapabilityActivity.kt").read_text()
        original = HOST.parent / "next/feature/yfiles/impl/src/main/java/com/yagay/ysuite/feature/yfiles/YFilesFeatureScreen.kt"
        text = original.read_text()
        for tab in ("Files", "Transfers", "Tools", "Settings"):
            self.assertIn("YFilesTab." + tab, text)
        self.assertNotIn("setComponent", page)

if __name__ == "__main__":
    unittest.main()
