import unittest
import importlib.util
import json
from pathlib import Path
import xml.etree.ElementTree as ET

HOST = Path(__file__).resolve().parents[2] / "plugin-host"
SRC = HOST / "src/main/java/com/yagay/ysuite/plugins"
A = "{http://schemas.android.com/apk/res/android}"
SPEC = importlib.util.spec_from_file_location("pack", HOST.parent / "tools/build_suite_capability_packs.py")
PACK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PACK)

class SuiteCapabilityPacks(unittest.TestCase):
    def test_pack_has_only_declarations_and_never_requests_permissions(self):
        path = HOST / "file-capability/src/main/AndroidManifest.xml"
        manifest = ET.parse(path).getroot()
        self.assertEqual([node.tag for node in manifest], ["application"])
        app = manifest.find("application")
        self.assertEqual(app.get(A+"hasCode"), "false")
        self.assertEqual([node.tag for node in app], ["meta-data", "meta-data"])
        self.assertNotIn("file-capability", (HOST / "build.gradle.kts").read_text())

    def test_build_template_has_no_executable_components(self):
        folder = HOST / "file-capability"
        source = (folder / "src/main/AndroidManifest.xml").read_text()
        entries = json.loads((folder / "packs.json").read_text())
        self.assertEqual({x["id"] for x in entries}, {"files.saf", "nfc.reader", "downloads.queue"})
        for entry in entries:
            manifest = ET.fromstring(PACK.manifest(entry, source))
            self.assertEqual(manifest.attrib["package"], entry["package"])
            self.assertIn(entry["id"], [m.get(A+"value") for m in manifest.findall("application/meta-data")])
            with self.assertRaises(ValueError):
                PACK.manifest(entry, source.replace("</application>", "<service /></application>"))

    def test_no_placeholder_can_route_a_privileged_operation(self):
        manifest = ET.parse(HOST / "src/main/AndroidManifest.xml").getroot()
        for name in (".SuiteFilesCapabilityActivity", ".SuiteNfcCapabilityActivity", ".SuiteDownloadCapabilityActivity"):
            activity, = (node for node in manifest.findall("application/activity") if node.get(A+"name") == name)
            self.assertEqual(activity.get(A+"exported"), "false")
            self.assertIsNone(activity.find("intent-filter"))
        route = (SRC / "SuiteCapabilityPacks.kt").read_text()
        self.assertIn("app.flags and ApplicationInfo.FLAG_HAS_CODE != 0", route)
        self.assertIn("it.pkg == info.packageName && it.id == id", route)
        self.assertIn("!info.requestedPermissions.isNullOrEmpty()", route)
        self.assertNotIn("getStringExtra", route)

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
