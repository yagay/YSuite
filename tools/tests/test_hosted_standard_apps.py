import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


class HostedStandardAppsTest(unittest.TestCase):
    def test_standard_ui_is_only_opened_by_same_signed_host(self):
        repo = Path(__file__).resolve().parents[2]
        a = "{http://schemas.android.com/apk/res/android}"
        for plugin in ("yfiles", "ydownload"):
            with self.subTest(plugin=plugin):
                path = repo / f"plugins/{plugin}/app/src/hostedStandard/AndroidManifest.xml"
                self.assertTrue(path.is_file(), "Missing hosted variant manifest")
                app = ET.parse(path).getroot().find("application")
                alias, = [x for x in app.findall("activity-alias") if x.get(a+"exported")=="true"]
                self.assertEqual(alias.get(a+"permission"), "com.yagay.YSuite.capabilitypilot.OBSERVE")
                self.assertIn("HostedStandardActivity", alias.get(a+"targetActivity"))
                self.assertEqual(alias.find(".//action").get(a+"name"), "com.yagay.ycommon.CAPABILITY_EXTENSION")
                self.assertTrue(any(m.get(a+"name")=="com.yagay.ysuite.STANDARD_UI_ONLY"
                                    and m.get(a+"value")=="true" for m in app.findall("meta-data")))
