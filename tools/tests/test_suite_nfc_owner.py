from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
A = '{http://schemas.android.com/apk/res/android}'

class NfcOwnerTest(unittest.TestCase):
    def test_only_suite_can_open_reader_mode(self):
        host = ET.parse(ROOT / 'plugin-host/src/embeddedPreview/AndroidManifest.xml').getroot()
        plug = ET.parse(ROOT / 'plugins/ynfc/app/src/main/AndroidManifest.xml').getroot()
        self.assertTrue(any(p.get(A+'name') == 'android.permission.NFC' for p in host.findall('uses-permission')))
        self.assertFalse(any(p.get(A+'name') == 'android.permission.NFC' for p in plug.findall('uses-permission')))
        permissions = {p.get(A+'name'): p.get(A+'protectionLevel') for p in host.findall('permission')}
        self.assertEqual(permissions['${applicationId}.PLUGIN_CAPABILITY'], 'signature')
        scanner = host.find('application/activity')
        self.assertEqual(scanner.get(A+'permission'), '${applicationId}.PLUGIN_CAPABILITY')
        self.assertFalse(scanner.findall('intent-filter'))

    def test_reader_consumes_explicit_user_action_and_closes_with_activity(self):
        scanner = next((ROOT / 'plugin-host').rglob('SuiteCapabilityActivity.kt')).read_text()
        self.assertIn('callingPackage', scanner)
        self.assertIn('checkSignatures', scanner)
        self.assertIn('setOnClickListener', scanner)
        self.assertIn('override fun onPause()', scanner)
        self.assertIn('reader.stop()', scanner)
        self.assertNotIn('tag.id', scanner)

if __name__ == '__main__':
    unittest.main()
