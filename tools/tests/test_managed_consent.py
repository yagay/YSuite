from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
A = "{http://schemas.android.com/apk/res/android}"

class ManagedConsentTest(unittest.TestCase):
    def test_all_original_apps_expose_only_a_settings_uri_for_consent(self):
        manifests = sorted((ROOT / "plugins").glob("*/app/src/main/AndroidManifest.xml"))
        self.assertEqual(len(manifests), 11)
        for file in manifests:
            app = ET.parse(file).getroot().find("application")
            with self.subTest(file=file):
                bridge, = [p for p in app.findall("provider")
                    if p.get(A+"authorities") == "${applicationId}.ycommon.managed-consent"]
                self.assertEqual(bridge.get(A+"exported"), "false")
                self.assertEqual(bridge.get(A+"grantUriPermissions"), "false")
                self.assertEqual([g.attrib for g in bridge.findall("grant-uri-permission")],
                                 [{A+"path":"/settings"}])
                signed, = [p for p in app.findall("provider")
                    if p.get(A+"authorities") == "${applicationId}.ycommon.managed-page"]
                self.assertEqual(signed.get(A+"permission"), "com.yagay.YSuite.plugins.MANAGED_PAGE")
                self.assertEqual(signed.get(A+"grantUriPermissions"), "false")
                self.assertNotEqual(signed.get(A+"name"), bridge.get(A+"name"))
                consent, = [a for a in app.findall("activity")
                    if a.get(A+"name") == "com.yagay.ysuite.plugin.SuiteManagedConsentActivity"]
                self.assertEqual(consent.get(A+"exported"), "true")
                self.assertEqual(consent.findall("intent-filter"), [])

    def test_user_action_and_exact_activity_result(self):
        c = (ROOT / "plugins/feature-build/src/main/java/com/yagay/ysuite/plugin/SuiteManagedConsentActivity.java").read_text()
        self.assertIn("MANAGER.equals(getCallingPackage())", c)
        self.assertIn("MANAGER.equals(activity.getPackageName())", c)
        self.assertIn("setResult(RESULT_CANCELED)", c)
        self.assertIn("setPositiveButton", c)
        self.assertIn("FLAG_GRANT_PERSISTABLE_URI_PERMISSION", c)
        self.assertNotIn("FLAG_GRANT_PREFIX_URI_PERMISSION", c)
        self.assertIn("context.revokeUriPermission(YManagedPageGrant.settingsUri", c)
        page = (ROOT / "plugin-host/src/main/java/com/yagay/ysuite/plugins/ManagedPluginPageActivity.kt").read_text()
        self.assertIn("startActivityForResult(target, REQUEST_CONSENT)", page)
        self.assertIn("result == RESULT_OK && !YManagedPageGrant.accept(this, pkg, data)", page)
        self.assertIn("releasePersistableUriPermission", page)
        self.assertIn('if (id == "settings") YManagedPageGrant.fetch', page)
