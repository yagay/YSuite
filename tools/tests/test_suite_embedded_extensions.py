from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
HOST = ROOT / 'plugin-host/src/main'
PKG = HOST / 'java/com/yagay/ysuite/plugins'
PLUGIN = ROOT / 'plugins/yfiles/app/src/main'
A = '{http://schemas.android.com/apk/res/android}'

class SuiteEmbedding(unittest.TestCase):
    def test_discovered_plugins_use_one_trusted_route_not_a_hard_coded_package(self):
        host = (PKG / 'EmbeddedPluginActivity.kt').read_text()
        for token in ('queryIntentActivities', 'knownActivityEmbeddingCerts', 'checkSignatures',
                      'SPLIT_AVAILABLE', 'startActivityForResult', 'singleOrNull'):
            self.assertIn(token, host)
        for forbidden in ('com.yagay.yfiles', 'FLAG_ACTIVITY_NEW_TASK', 'getLaunchIntentForPackage'):
            self.assertNotIn(forbidden, host)
        route = (PKG / 'PluginHostActivity.kt').read_text().split('private fun open(plugin:', 1)[1].split('private fun details', 1)[0]
        self.assertLess(route.index('EmbeddedPluginActivity'), route.index('registry.openIntent(plugin)'))

    def test_yfiles_is_an_independent_original_screen_and_checks_real_embedding(self):
        manifest = ET.parse(PLUGIN / 'AndroidManifest.xml').getroot()
        app = manifest.find('application')
        entry = app.find('activity')
        self.assertEqual(entry.get(A + 'allowUntrustedActivityEmbedding'), 'false')
        self.assertEqual(entry.get(A + 'knownActivityEmbeddingCerts'), '@string/ysuite_host_certificate')
        self.assertFalse(any(x.get(A + 'name') == 'android.intent.category.LAUNCHER'
                             for x in manifest.findall('.//category')))
        source = next(PLUGIN.glob('java/**/MainActivity.kt')).read_text()
        gate = (ROOT / 'plugins/embedded-build/src/main/kotlin/com/yagay/ysuite/embedded/TrustedEmbeddedPluginActivity.kt').read_text()
        self.assertIn('callingPackage', gate)
        self.assertIn('checkSignatures', gate)
        self.assertLess(gate.index('if (!trustedEmbedded())'), gate.index('PluginContent()'))
        self.assertIn('createWithoutRoot(this)', source)
        self.assertIn('YFilesFeatureScreen(environment', source)
        self.assertIn("project(':next:feature:' + spec.id + ':impl')", (ROOT / 'plugins/embedded-build/app.gradle').read_text())

    def test_shared_settings_explicitly_bind_direct_app_dependencies(self):
        settings = (ROOT / 'plugins/embedded-build/settings.gradle').read_text()
        declared = settings.split("def featureDirs =", 1)[1].splitlines()[0]
        for module in ('core:ui', 'core:logging:api', 'core:logging:android', 'core:platform:api'):
            self.assertIn("'" + module + "'", declared)

    def test_ydownload_keeps_its_original_engine_behind_the_same_gate(self):
        root = ROOT / 'plugins/ydownload/app/src/main'
        source = next(root.glob('java/**/MainActivity.kt')).read_text()
        self.assertIn('TrustedEmbeddedPluginActivity()', source)
        self.assertIn('YDownloadEnvironmentFactory.create(', source)
        self.assertIn('YDownloadFeatureScreen(environment', source)
        app = ET.parse(root / 'AndroidManifest.xml').getroot().find('application')
        self.assertEqual(app.find('activity').get(A + 'knownActivityEmbeddingCerts'), '@string/ysuite_host_certificate')


if __name__ == '__main__':
    unittest.main()
