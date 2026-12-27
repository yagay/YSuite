from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
A = '{http://schemas.android.com/apk/res/android}'

class CapabilityContractTest(unittest.TestCase):
    def test_suite_owns_the_only_signature_bound_entry(self):
        manifest = ET.parse(ROOT / 'plugin-host/src/embeddedPreview/AndroidManifest.xml').getroot()
        exposed = {node.get(A+'name'): node for node in manifest.findall('application/activity')}
        self.assertEqual(set(exposed), {'.SuiteCapabilityActivity'})
        self.assertEqual(exposed['.SuiteCapabilityActivity'].get(A+'permission'), '${applicationId}.PLUGIN_CAPABILITY')
        self.assertFalse(exposed['.SuiteCapabilityActivity'].findall('intent-filter'))
        self.assertEqual(manifest.find('permission').get(A+'protectionLevel'), 'signature')

    def test_typed_operation_is_shared_and_never_trusts_a_claimed_caller(self):
        contract = next((ROOT / 'libs/suite-capability-contract').rglob('SuiteCapability.java')).read_text()
        scanner = next((ROOT / 'plugin-host').rglob('SuiteCapabilityActivity.kt')).read_text()
        client = next((ROOT / 'plugins/ynfc').rglob('MainActivity.kt')).read_text()
        app_config = (ROOT / 'plugins/embedded-build/app.gradle').read_text()
        declared_path = app_config.split('sourceSets.main.java.srcDir("', 1)[1].split('"')[0]
        self.assertEqual((ROOT / 'plugins/ynfc/app' / declared_path).resolve(),
                         ROOT / 'libs/suite-capability-contract/src/main/java')
        self.assertIn('NFC_SCAN', contract)
        self.assertIn('canRequest', scanner)
        self.assertIn('callingPackage', scanner)
        self.assertIn('checkSignatures', scanner)
        self.assertIn('SuiteCapability.NFC_SCAN.action', client)
        self.assertNotIn('getStringExtra("caller', scanner)
        self.assertLess(scanner.index('if (!validCaller())'), scanner.index('ForegroundNfcReader(this)'))

if __name__ == '__main__':
    unittest.main()
