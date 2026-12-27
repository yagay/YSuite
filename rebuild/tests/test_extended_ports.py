"""Source contract checks, not Android/device execution."""
from pathlib import Path
import unittest, json, sys, tempfile, xml.etree.ElementTree as ET
from unittest.mock import patch
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT))
import tools,upstream

def host(name):return (ROOT/'host/src/main/java/com/yagay/ysuite/dynamic'/name).read_text()
def sdk(name):return (ROOT/'plugin-sdk/src/main/java/com/yagay/ysuite/pluginsdk'/name).read_text()
class ExtendedPorts(unittest.TestCase):
    def test_background_delivery_requires_consent_and_same_uid(self):
        broker=host('HostEventBroker.java')
        self.assertIn('catalog.eventEnabled',broker)
        self.assertIn('m.sendingUid==entry.uid()',broker)
        self.assertIn('FAILURES.merge',broker)
        self.assertIn('ArrayBlockingQueue<>(64)',broker)
        self.assertIn('authorized(msg.sendingUid)',sdk('HostedPluginService.java'))
        self.assertIn('if(ACTION.equals(intent.getAction()))release()',sdk('HostedPluginService.java'))
    def test_notification_lifecycle_routes_original_store(self):
        src=next((ROOT/'plugins/ynotify/app/src/main/java').rglob('PluginService.java')).read_text()
        self.assertIn('EventStore.saveBlocking',src)
        self.assertIn('EventStore.markRemovedBlocking',src)
        self.assertIn('CapturePolicy.isIgnored',src)
        self.assertIn('notification_removed',host('HostNotificationListener.java'))
        self.assertIn('VISIBILITY_SECRET',host('HostNotificationListener.java'))
        self.assertIn('android.widget.Toast',host('HostAccessibility.java'))
    def test_file_mutation_boundary(self):
        s=host('HostFileOperations.java')
        for token in ('isExternalStorageManager','isSymbolicLink','canonical.startsWith(base)','Files.createTempFile','Files.delete(source)'):
            self.assertIn(token,s)
        self.assertNotIn('deleteRecursively',s)
        self.assertIn('copy_file',host('PluginPageActivity.java'))
    def test_download_ownership(self):
        s=host('HostOperations.java')
        self.assertIn('downloadPrefs(context,plugin).contains',s)
        self.assertIn('NOT_OWNED',s)
        self.assertIn('STATUS_FAILED',s)
    def test_nfc_and_document_grants(self):
        s=host('PluginPageActivity.java')
        for token in ('enableReaderMode','disableReaderMode','nfcGeneration','grantUriPermission(entry.pkg()','revokeUriPermission(entry.pkg()','ACTION_OPEN_DOCUMENT'):
            self.assertIn(token,s)
    def test_original_paddle_offline(self):
        p=ROOT/'plugins/yfloat'
        self.assertTrue((p/'ppocr-sdk/src/main/java/com/paddle/ocr/PaddleOCR.kt').is_file())
        self.assertIn("project(':ppocr-sdk')",(p/'app/build.gradle').read_text())
        src=next(p.rglob('LocalPaddlePort.kt')).read_text()
        self.assertIn('PaddleOCR.create',src)
        self.assertIn('engine.recognize(selected)',src)
        self.assertIn('CropMath.viewRectFloorCeil',src)
        self.assertNotIn('HttpURLConnection',src)
    def test_diagnostics_no_database_exports(self):
        s=host('HostDiagnostics.java')
        self.assertIn('collectLogTails()',s)
        self.assertIn('m.sendingUid==entry.uid()',s)
        self.assertNotIn('getDatabasePath',s)
        self.assertIn('DIAGNOSTIC_REQUEST',sdk('HostedPluginService.java'))
    def test_upstream_configuration_and_validation(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);tools.create(root,'test-plugin','Example','com.sample.example',[])
            with patch.object(upstream,'git',return_value=b''):
                upstream.configure(root,'test-plugin','owner/repo','main')
                self.assertEqual(tools.check(root/'test-plugin')['upstream']['repository'],'owner/repo')
                with self.assertRaises(ValueError):upstream.configure(root,'test-plugin','../repo','main')
                with self.assertRaises(ValueError):upstream.configure(root,'test-plugin','owner/repo','--all')
            with patch.object(upstream,'git',side_effect=[b'',("a"*40+"\trefs/heads/main\n").encode()]):
                self.assertEqual(upstream.remote_head(tools.check(root/'test-plugin')),'a'*40)
    def test_original_plugins_still_incomplete_gate(self):
        ports=[p for p in tools.discover(ROOT/'plugins') if p.get('originalPackage')]
        self.assertEqual(len(ports),11)
        self.assertTrue(all(p['migrationState'].startswith('partial') for p in ports))
if __name__=='__main__':unittest.main()
