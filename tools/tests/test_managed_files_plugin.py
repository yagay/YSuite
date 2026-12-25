from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
A = '{http://schemas.android.com/apk/res/android}'

class ManagedFilesManifestTest(unittest.TestCase):
    def test_document_commands_have_separate_exact_os_grant(self):
        manifest = ET.parse(ROOT / 'plugins/yfiles/app/src/main/AndroidManifest.xml')
        providers = manifest.findall('./application/provider')
        matching = [p for p in providers if p.get(A+'authorities') == '${applicationId}.ysuite.documents-v1']
        self.assertEqual(len(matching), 1, 'Managed documents must have an independent provider')
        provider = matching[0]
        self.assertEqual(provider.get(A+'exported'), 'false')
        self.assertEqual(provider.get(A+'grantUriPermissions'), 'false')
        self.assertEqual([x.attrib for x in provider.findall('grant-uri-permission')], [{A+'path':'/selected'}])
        legacy = next(p for p in providers if p.get(A+'authorities') == '${applicationId}.ycommon.managed-consent')
        self.assertEqual([x.attrib for x in legacy.findall('grant-uri-permission')], [{A+'path':'/settings'}])
