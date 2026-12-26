import tomllib
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
HOST = ROOT / "plugin-host/src/main"
A = "{http://schemas.android.com/apk/res/android}"
SOURCE = HOST / "java/com/yagay/ysuite/plugins"


class PluginLifecycleTest(unittest.TestCase):
    def test_repo_plugins_keep_discovery_without_a_desktop_entry(self):
        configs = list((ROOT / "plugins").glob("*/ycommon.toml"))
        self.assertEqual(len(configs), 11)
        for path in configs:
            with self.subTest(plugin=path.parent.name):
                plugin = tomllib.loads(path.read_text())["plugin"]
                self.assertTrue(plugin["generateManifest"])
                self.assertFalse(plugin["launcherIcons"])
                manifest = ET.parse(path.parent / "app/src/main/AndroidManifest.xml")
                categories = [x.get(A + "name") for x in manifest.findall(".//intent-filter/category")]
                self.assertNotIn("android.intent.category.LAUNCHER", categories)
                self.assertNotIn("android.intent.category.LEANBACK_LAUNCHER", categories)

    def test_manager_routes_lifecycle_through_public_android_ui(self):
        host = (SOURCE / "PluginHostActivity.kt").read_text()
        flow = (SOURCE / "PluginLifecycle.kt").read_text()
        for token in ("installLocalPlugin()", "showPluginPermissions(plugin)", "uninstallPlugin(plugin)", "lifecycle.stage("):
            self.assertIn(token, host)
        for token in ("Intent.ACTION_OPEN_DOCUMENT", "Intent.ACTION_DELETE", "Settings.ACTION_APPLICATION_DETAILS_SETTINGS",
                      "PackageManager.GET_PERMISSIONS", "REQUESTED_PERMISSION_GRANTED", "Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES"):
            self.assertIn(token, flow)
        for token in ("Runtime.getRuntime", "ProcessBuilder", "grantRuntimePermission", "PackageInstaller.Session", "DexClassLoader"):
            self.assertNotIn(token, flow)

    def test_download_callbacks_can_return_without_a_launcher(self):
        impl = ROOT / "next/feature/ydownload/impl/src/main/java/com/yagay/ysuite/feature/ydownload"
        for name in ("YDownloadCaptureActivity.kt", "YDownloadNotificationManager.kt"):
            self.assertIn("yDownloadEntryIntent(", (impl / name).read_text())
        entry = (impl / "YDownloadEntryIntent.kt").read_text()
        self.assertIn('Intent("com.yagay.ycommon.PLUGIN_ENTRY")', entry)
        self.assertIn(".setPackage(context.packageName)", entry)
        self.assertIn("getLaunchIntentForPackage(context.packageName)", entry)

    def test_manager_has_only_user_confirmed_uninstall_permission(self):
        manifest = ET.parse(HOST / "AndroidManifest.xml")
        names = {x.get(A + "name") for x in manifest.findall("uses-permission")}
        self.assertIn("android.permission.REQUEST_DELETE_PACKAGES", names)
        self.assertNotIn("android.permission.DELETE_PACKAGES", names)
        self.assertNotIn("android.permission.GRANT_RUNTIME_PERMISSIONS", names)

if __name__ == "__main__":
    unittest.main()
