import json
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
A = "{http://schemas.android.com/apk/res/android}"

class ProductionManagedPagesTest(unittest.TestCase):
    def test_all_original_plugins_opt_in_without_changing_permissions_or_package(self):
        specs = {p.parent.name: p for p in (ROOT / "plugins").glob("*/plugin.json")}
        self.assertEqual(set(specs), {"ydiag", "ydownload", "yentrycleaner", "yfiles", "yfloat",
            "yminiguard", "ynfc", "ynotify", "yparam", "ypower", "ytaskmanager"})
        common = json.loads((ROOT / "plugin-host/ycommon.lock.json").read_text())
        for pid, descriptor in specs.items():
            with self.subTest(pid=pid):
                spec = json.loads(descriptor.read_text())
                self.assertEqual(spec["common"], {k: common[k] for k in spec["common"]})
                app = descriptor.parent / "app"
                manifest = ET.parse(app / "src/main/AndroidManifest.xml").getroot()
                provider, = [row for row in manifest.findall("./application/provider")
                    if row.get(A+"authorities") == "${applicationId}.ycommon.managed-page"]
                self.assertEqual(provider.get(A+"permission"), "com.yagay.YSuite.plugins.MANAGED_PAGE")
                self.assertEqual(provider.get(A+"exported"), "true")
                self.assertEqual(provider.get(A+"grantUriPermissions"), "false")
                name = provider.get(A+"name")
                stem = name.replace(".", "/")
                if name == "com.yagay.ysuite.plugin.SuiteManagedOverviewProvider":
                    path = ROOT / "plugins/feature-build/src/managed/java" / (stem+".java")
                    self.assertIn('"'+spec["applicationId"]+'"', path.read_text())
                else:
                    options = [app / "src/main/java" / (stem+".java"), app / "src/managedPage/java" / (stem+".kt")]
                    path, = [option for option in options if option.is_file()]
                self.assertIn('"com.yagay.YSuite.plugins"', path.read_text())

    def test_manager_checks_authorization_before_route(self):
        source = (ROOT / "plugin-host/src/main/java/com/yagay/ysuite/plugins/SuiteManagedAccess.kt").read_text()
        self.assertIn("PackageManager.SIGNATURE_MATCH", source)
        self.assertIn("provider.readPermission != permission", source)
        self.assertIn("provider.writePermission != permission", source)
        self.assertNotIn("getContentResolver", source)
        host = (ROOT / "plugin-host/src/main/java/com/yagay/ysuite/plugins/PluginHostActivity.kt").read_text()
        route = host.split("    private fun open(plugin:",1)[1].split("    private fun openStandalone(",1)[0]
        protected = route.split("        // Extensions outside this repository",1)[0]
        self.assertIn("if (SuiteManagedAccess.isOriginal(pkg))", protected)
        self.assertIn("startActivity(ManagedPluginPageActivity.open(this, pkg))", protected)
        self.assertNotIn("openStandalone", protected)
        self.assertNotIn("registry.openIntent", protected)
        self.assertIn("openStandalone(plugin)", route)
        screen = (ROOT / "plugin-host/src/main/java/com/yagay/ysuite/plugins/ManagedPluginPageActivity.kt").read_text()
        self.assertIn("YManagedPageWire.fetch",screen)
        self.assertIn("State.SIGNER_MISMATCH",screen)
        self.assertNotIn("startActivity(",screen)
        self.assertNotIn("registry.openIntent",screen)
        build = (ROOT / "plugin-host/build.gradle.kts").read_text()
        self.assertIn('file("../plugins")',build)
        self.assertIn("SUITE_PLUGIN_PACKAGES",build)
        self.assertIn('SuiteManagedAccess.inspect(app,p.candidate().packageName())', host)

if __name__ == "__main__":
    unittest.main()
