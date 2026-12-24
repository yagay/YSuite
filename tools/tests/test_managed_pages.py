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


    def test_queue_projection_reads_only_display_columns(self):
        source = (REPO / "next/feature/ydownload/impl/src/main/java/com/yagay/ysuite/feature/ydownload/YDownloadRepository.kt").read_text()
        self.assertIn("fun readManagedQueuePage", source)
        projection = source.split("fun readManagedQueuePage", 1)[1].split("private fun queryAll", 1)[0]
        for field in ("COL_FILE_NAME", "COL_TOTAL_BYTES", "COL_DOWNLOADED_BYTES", "COL_STATE"):
            self.assertIn(field, projection)
        for secret in ("COL_URL", "COL_COOKIES", "COL_PASSWORD", "ALL_COLUMNS", "COL_OUTPUT_URI"):
            self.assertNotIn(secret, projection)

    def test_files_access_page_has_one_non_delegating_provider_and_internal_route(self):
        base = REPO / "plugins/yfiles/app/src/hostedStandard"
        manifest = ET.parse(base / "AndroidManifest.xml")
        endpoints = [p for p in manifest.findall("./application/provider")
                     if p.get(A + "authorities") == "${applicationId}.ycommon.managed-page"]
        self.assertEqual(len(endpoints), 1)
        endpoint = endpoints[0]
        self.assertEqual(endpoint.get(A + "permission"), "com.yagay.YSuite.capabilitypilot.OBSERVE")
        self.assertEqual(endpoint.get(A + "grantUriPermissions"), "false")
        source = (base / "java/com/yagay/yfiles/FilesManagedPageProvider.kt").read_text()
        self.assertIn("DocumentTreeStore(c).trees()", source)
        self.assertIn("persistedUriPermissions", source)
        self.assertNotIn("contentResolver.query", source)
        self.assertNotIn("takePersistableUriPermission", source)
        self.assertIn("= false", source.split("override fun writeChoice", 1)[1])
        pilot = (REPO / "plugin-host/src/capabilityPilot/java/com/yagay/ysuite/pilot/PilotActivity.java").read_text()
        self.assertIn("ManagedPluginDialog.show", pilot)
        self.assertIn("查看文件夹授权", pilot)
