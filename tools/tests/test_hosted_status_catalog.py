import json
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

REPO = Path(__file__).resolve().parents[2]
STATUS = REPO / "plugin-host/hosted-status"
A = "{http://schemas.android.com/apk/res/android}"
HOST = "com.yagay.YSuite.capabilitypilot"
EXISTING = {"ydiag", "ydownload", "yfiles", "ynfc", "yparam", "ytaskmanager"}

class HostedStatusCatalog(unittest.TestCase):
    def test_every_suite_plugin_has_an_independent_trial_route(self):
        source = STATUS / "extensions.json"
        self.assertTrue(source.is_file(), "Missing read-only trial catalog")
        rows = json.loads(source.read_text())
        self.assertEqual(set(rows) | EXISTING,
                         {p.parent.name for p in (REPO / "plugins").glob("*/plugin.json")})
        self.assertFalse(set(rows) & EXISTING)
        queries = ET.parse(REPO / "plugin-host/src/capabilityPilot/AndroidManifest.xml")
        authorities = {node.get(A+"authorities") for node in queries.findall("./queries/provider")}
        host = (REPO / "plugin-host/src/capabilityPilot/java/com/yagay/ysuite/pilot/PilotCatalog.java").read_text()
        for key, row in rows.items():
            with self.subTest(plugin=key):
                meta = json.loads((REPO / f"plugins/{key}/plugin.json").read_text())
                pkg = meta["applicationId"] + ".hostedtest"
                self.assertEqual(row["package"], pkg)
                self.assertIn(pkg + ".ycommon.managed-page", authorities)
                self.assertIn(pkg, host)
        manifest = ET.parse(STATUS / "src/main/AndroidManifest.xml")
        app = manifest.find("application")
        self.assertEqual([x.tag for x in app], ["meta-data", "provider"])
        self.assertFalse(manifest.findall("uses-permission"))
        self.assertEqual(app.find("provider").get(A+"permission"), HOST+".OBSERVE")
        self.assertEqual(app.find("provider").get(A+"grantUriPermissions"), "false")
