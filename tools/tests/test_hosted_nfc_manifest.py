import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


class HostedNfcManifestTest(unittest.TestCase):
    def test_optional_nfc_extension_exports_only_a_signed_provider_without_any_activity(self):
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
        self.assertEqual([i.tag for i in app], ["meta-data", "provider"])
        endpoint = app.find("provider")
        self.assertEqual(endpoint.get(attr("permission")), "com.yagay.YSuite.capabilitypilot.OBSERVE")
        self.assertEqual(endpoint.get(attr("grantUriPermissions")), "false")
        self.assertEqual(endpoint.get(attr("authorities")), "${applicationId}.ycommon.managed-page")
        self.assertEqual(app.find("meta-data").get(attr("name")), "com.yagay.ysuite.NFC_STATUS_ONLY")
