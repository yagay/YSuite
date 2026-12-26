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
        self.assertIn("ACTION_OPEN_DOCUMENT_TREE", page)
        self.assertIn("takePersistableUriPermission", page)
        self.assertIn("releasePersistableUriPermission", page)
        self.assertNotIn("setComponent", page)

if __name__ == "__main__":
    unittest.main()
