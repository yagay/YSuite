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
        self.assertIn('callingPackage', source)
        self.assertIn('checkSignatures', source)
        self.assertLess(source.index('if (!trustedEmbedded())'), source.index('YFilesFeatureScreen(environment'))
        self.assertIn('createWithoutRoot(this)', source)
        self.assertIn("project(':next:feature:yfiles:impl')", (ROOT / 'plugins/yfiles/app/build.gradle').read_text())

if __name__ == '__main__':
    unittest.main()
