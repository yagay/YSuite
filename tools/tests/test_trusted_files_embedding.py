import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
HOST = ROOT / "plugin-host/src/main/java/com/yagay/ysuite/plugins"
TRIAL = ROOT / "plugins/yfiles/app/src/embeddingTrial"
A = "{http://schemas.android.com/apk/res/android}"

class TrustedFilesEmbedding(unittest.TestCase):
    def test_entry_cannot_render_outside_trusted_embedding(self):
        manifest = ET.parse(TRIAL / "AndroidManifest.xml").getroot()
        entry = manifest.find("application/activity")
        self.assertEqual(entry.get(A+"knownActivityEmbeddingCerts"), "@string/ysuite_embedding_host_cert")
        self.assertNotEqual(entry.get(A+"allowUntrustedActivityEmbedding"), "true")
        self.assertIsNone(entry.find("intent-filter"))
        code = (TRIAL / "java/com/yagay/yfiles/EmbeddedFilesActivity.kt").read_text()
        for condition in ("callingPackage", "checkSignatures", "isActivityEmbedded"):
            self.assertIn(condition, code)
        self.assertLess(code.index("if (!trustedEmbedded())"), code.index("createWithoutRoot(this)"))

    def test_trial_publishes_yfiles_conventions_before_assembly(self):
        workflow = (ROOT / ".github/workflows/plugin-host.yml").read_text()
        trial = workflow.split("name: Build and verify isolated YFiles embedding pair", 1)[1].split("name: Build and verify original-source declaration APKs", 1)[0]
        self.assertIn("plugin_manager.py prepare yfiles --sdk-source", trial)
        self.assertLess(trial.index("plugin_manager.py prepare"), trial.index("gradle -p ysuite/plugins/yfiles"))

    def test_trial_declares_the_navigation_ui_as_a_direct_dependency(self):
        script = (ROOT / "plugins/feature-build/app.gradle").read_text()
        deps = script.split("dependencies {", 1)[1].split("if (embeddingTrial) {", 1)[1].split("}", 1)[0]
        self.assertIn("implementation project(':next:core:ui')", deps)

    def test_host_has_no_external_launcher_fallback(self):
        code = (HOST / "FilesEmbeddingActivity.kt").read_text()
        for check in ("SPLIT_AVAILABLE", "checkSignatures", "knownActivityEmbeddingCerts", "startActivityForResult"):
            self.assertIn(check, code)
        for forbidden in ("FLAG_ACTIVITY_NEW_TASK", "getLaunchIntentForPackage", "ACTION_MAIN"):
            self.assertNotIn(forbidden, code)

if __name__ == "__main__":
    unittest.main()
