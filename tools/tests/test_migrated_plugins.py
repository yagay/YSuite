import importlib.util
from pathlib import Path
import tomllib
import unittest
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("plugin_manager", root / "tools/plugin_manager.py")
manager = importlib.util.module_from_spec(spec)
spec.loader.exec_module(manager)
A = "{http://schemas.android.com/apk/res/android}"


class MigratedPluginTest(unittest.TestCase):
    def test_each_original_feature_has_its_own_common_project(self):
        features = tomllib.loads((root / "config/features.toml").read_text())["feature"]
        for original in features:
            if not original.get("standalone_enabled"):
                continue
            key = original["id"]
            with self.subTest(plugin=key):
                path = root / "plugins" / key
                plugin = manager.check(path)
                self.assertEqual(plugin["common"]["version"], "0.13.2")
                self.assertEqual(plugin["applicationId"], original["standalone_package"])
                self.assertEqual(plugin["migration"]["entry"], original["entry_activity"])
                self.assertEqual(plugin["migration"]["source"], original["project_dir"])
                self.assertEqual(plugin["migration"]["capabilities"], original["capabilities"])
                expected = [hook["class"] for hook in original.get("hooks", [])]
                hook_dir = path / "app/src/main/resources/META-INF/xposed"
                self.assertEqual((hook_dir / "java_init.list").read_text().splitlines(), expected)
                manifest = ET.parse(path / "app/src/main/AndroidManifest.xml").getroot()
                app = manifest.find("application")
                self.assertEqual(app.get(A+"name"), "com.yagay.ysuite.plugin.CommonPluginApplication")
                self.assertIsNotNone(app.find("activity-alias"))
                self.assertEqual(app.find("activity-alias").get(A+"targetActivity"), original["entry_activity"])
                self.assertEqual(app.find("activity-alias").get(A+"enabled"), "false",
                                 "The desktop alias must be opt-in, without disabling the feature activity")
                self.assertEqual(app.find("activity-alias/intent-filter/category").get(A+"name"),
                                 "android.intent.category.LAUNCHER")
                self.assertNotEqual(app.find("activity").get(A+"enabled"), "false")
                portal = [a for a in app.findall("activity") if a.get(A+"name") ==
                          "com.yagay.ysuite.plugin.LauncherVisibilityActivity"]
                self.assertEqual(len(portal), 1, "YSuite needs an explicit component, never a broadcast receiver")
                self.assertEqual(portal[0].get(A+"exported"), "true")
                self.assertIsNone(portal[0].find("intent-filter"), "The control must not be implicitly discoverable")


                self.assertNotIn("StandaloneLauncher", ET.tostring(app, encoding="unicode"))
                self.assertNotIn("PLUGIN_ENTRY", ET.tostring(app, encoding="unicode"), "Common generates the one protocol entry")
