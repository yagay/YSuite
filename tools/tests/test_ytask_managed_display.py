from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
FEATURE = ROOT / "apps/YTaskManager/feature/src/main/java/com/yagay/YTaskManager"
PLUGIN = ROOT / "plugins/ytaskmanager/app/src/main"

class YTaskManagedDisplayTest(unittest.TestCase):
    def test_manifest_uses_owned_provider_for_both_routes(self):
        manifest = (PLUGIN / "AndroidManifest.xml").read_text()
        self.assertIn("TaskDisplayManagedProvider", manifest)
        self.assertIn("TaskDisplayConsentProvider", manifest)
        self.assertIn('android:path="/settings"', manifest)

    def test_ui_and_managed_writes_use_same_supported_interval_set(self):
        store = (FEATURE / "data/SettingsRepository.kt").read_text()
        screen = (FEATURE / "ui/TaskManagerScreen.kt").read_text()
        self.assertIn("SUPPORTED_REFRESH_INTERVALS", screen)
        self.assertIn("compareAndSetManagedDisplay", store)
        self.assertIn("reloadDisplayPreferences()", (FEATURE / "MainActivity.kt").read_text())
