import unittest
from pathlib import Path

SRC = Path(__file__).resolve().parents[2] / "plugin-host/src/main/java/com/yagay/ysuite/plugins"

class CapabilityLifecycle(unittest.TestCase):
    def test_all_hosted_compose_routes_share_pack_removal_guard(self):
        for cls in ("SuiteFilesCapabilityActivity", "SuiteDownloadCapabilityActivity", "SuiteNfcCapabilityActivity"):
            source = (SRC / (cls + ".kt")).read_text()
            self.assertIn(": SuiteCapabilityActivity()", source)
        source = (SRC / "SuiteCapabilityActivity.kt").read_text()
        self.assertIn("Intent.ACTION_PACKAGE_REMOVED", source)
        self.assertIn("if (!available()) finish()", source)
        self.assertIn("unregisterReceiver", source)

if __name__ == "__main__":
    unittest.main()
