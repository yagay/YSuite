import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
A = "{http://schemas.android.com/apk/res/android}"

class ManagedPagesTest(unittest.TestCase):
    def test_download_settings_provider_is_explicit_and_cannot_delegate_uri_access(self):
        manifest = REPO / "plugins/ydownload/app/src/hostedStandard/AndroidManifest.xml"
        app = ET.parse(manifest).getroot().find("application")
        providers = [p for p in app.findall("provider")
                     if p.get(A + "authorities") == "${applicationId}.ycommon.managed-page"]
        self.assertEqual(len(providers), 1)
        self.assertEqual(providers[0].get(A + "permission"), "com.yagay.YSuite.capabilitypilot.OBSERVE")
        self.assertEqual(providers[0].get(A + "grantUriPermissions"), "false")
