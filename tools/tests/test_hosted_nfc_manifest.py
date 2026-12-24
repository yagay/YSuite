import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


class HostedNfcManifestTest(unittest.TestCase):
    def test_optional_nfc_extension_only_exports_its_y_suite_entry(self):
        repo = Path(__file__).resolve().parents[2]
        manifest_path = repo / "plugin-host/hosted-nfc/src/main/AndroidManifest.xml"
        self.assertTrue(manifest_path.is_file(), "Safe NFC extension has no manifest")
        manifest = ET.parse(manifest_path).getroot()
        ns = "{http://schemas.android.com/apk/res/android}"
        attr = lambda name: ns + name
        self.assertEqual({p.get(attr("name")) for p in manifest.findall("uses-permission")},
                         {"android.permission.NFC"})
        self.assertEqual(manifest.find("uses-feature").get(attr("required")), "false")
        app = manifest.find("application")
        self.assertEqual(app.get(attr("allowBackup")), "false")
        self.assertEqual([i.tag for i in app], ["meta-data", "activity", "activity-alias"])
        self.assertEqual(app.find("activity").get(attr("exported")), "false")
        alias = app.find("activity-alias")
        self.assertEqual(alias.get(attr("permission")), "com.yagay.YSuite.capabilitypilot.OBSERVE")
        self.assertEqual(alias.find(".//action").get(attr("name")), "com.yagay.ycommon.CAPABILITY_EXTENSION")
        self.assertEqual(alias.find(".//category").get(attr("name")), "android.intent.category.DEFAULT")
        self.assertEqual(app.find("meta-data").get(attr("name")), "com.yagay.ysuite.NFC_STATUS_ONLY")
