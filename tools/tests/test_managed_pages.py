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

    def test_pilot_static_tokens_match_common_v1_and_packaged_manifest(self):
        import re
        pilot = REPO / "plugin-host/src/capabilityPilot/java/com/yagay/ysuite/pilot"
        pattern = r"(?:hook|root):[a-z][a-z0-9]*(?:\.[a-z][a-z0-9]*){1,7}@[1-9][0-9]{0,2}"
        for feature, classes in {
            "ydiag": ("YDiagSnapshot", "YDiagResumeLease"),
            "yparam": ("YParamTextScale",),
            "ytaskmanager": ("YTaskMemory",),
        }.items():
            expected = set()
            for name in classes:
                text = (pilot / f"{name}.java").read_text()
                token = re.search(r'CAPABILITY\s*=\s*"([^"]+)"', text).group(1)
                self.assertRegex(token, f"^{pattern}$")
                expected.add(token)
            root = ET.parse(REPO / f"plugins/{feature}/app/src/hostedTrial/AndroidManifest.xml")
            meta = next(m for m in root.findall("./application/meta-data")
                        if m.get(A + "name") == "com.yagay.ycommon.HOST_CAPABILITIES")
            schema, *tokens = meta.get(A + "value").split(";")
            self.assertEqual(schema, "1")
            self.assertEqual(set(tokens), expected)
            self.assertEqual(len(tokens), len(expected))

    def test_hosted_kotlin_directory_is_compiled_and_apk_verifier_checks_dex(self):
        gradle = (REPO / "plugins/feature-build/app.gradle").read_text()
        hosted = gradle.split("} else if (hostedStandard) {", 1)[1].split("} else {", 1)[0]
        self.assertIn("sourceSets.main.kotlin.setSrcDirs(['src/hostedStandard/java'])", hosted)
        audit = (REPO / "tools/verify_capability_pilot_apks.py").read_text()
        self.assertIn('require_dex_class(apk, endpoint.get(a+"name"))', audit)
        self.assertIn('require_dex_class(apk, entry.get(a+"targetActivity"))', audit)

    def test_diagnostics_details_use_padded_wrapping_text_inside_cards(self):
        host = (REPO / "plugin-host/src/main/java/com/yagay/ysuite/plugins/PluginHostActivity.kt").read_text()
        diagnostics = host.split("            2 -> {", 1)[1].split("            3 -> {", 1)[0]
        self.assertNotIn("theme.pageSummary(", diagnostics)
        self.assertIn("addDiagnosticText(summary,", diagnostics)
        self.assertIn("addDiagnosticText(card,", diagnostics)
        renderer = host.split("private fun addDiagnosticText(", 1)[1].split("private fun render", 1)[0]
        self.assertIn("setPaddingRelative(", renderer)
        self.assertIn("theme.metrics.horizontalInset", renderer)
        self.assertIn("LinearLayout.LayoutParams(-1, -2)", renderer)
        self.assertNotIn("maxLines", renderer)
