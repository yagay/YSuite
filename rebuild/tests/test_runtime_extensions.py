import json
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

BASE=Path(__file__).resolve().parents[1]
HOST=BASE/'host/src/main/java/com/yagay/ysuite/dynamic'
def source(name): return (HOST/name).read_text()
def plugin(name): return BASE/'plugins'/name

class RuntimeExtensionContracts(unittest.TestCase):
    def test_range_transport(self):
        s=source('HostTransferJobs.java')
        for term in ('If-Range','Content-Range','ETag','getFD().sync()','AUTHORIZATION_REQUIRED','pendingOutput','recoverPublication','owner(e)','run.stopped.get()'):
            self.assertIn(term,s)
        self.assertIn('HostTransferJobs.revoke(context,e)',source('PluginCatalog.java'))
        self.assertIn('setPersisted(true)',s)
    def test_no_legacy_nfc_simulation_claim(self):
        s=next(plugin('ynfc').rglob('PollingHook.java')).read_text()
        self.assertIn('NfcPollingGuard.withoutPolling',s)
        self.assertIn('everBlocked',s)
        self.assertIn('com.android.nfc',s)
    def test_host_scope_contract(self):
        self.assertIn('systemTargets',source('PluginCatalog.java'))
        self.assertIn('systemTargets',source('HookBroker.java'))
    def test_new_runtime_hook_entrypoints(self):
        for name,cls in [('ydownload','DownloadPatchHook'),('ypower','PowerTraceHook'),('ydiag','DiagTraceHook'),('ynfc','NfcRuntimeHook')]:
            with self.subTest(name=name):
                self.assertTrue(list(plugin(name).rglob(cls+'.java')))
                manifest=(plugin(name)/'app/src/main/AndroidManifest.xml').read_text()
                self.assertIn(cls,manifest)
                ET.fromstring(manifest)
    def test_cpu_sampling_guards(self):
        s=next(plugin('ytaskmanager').rglob('CpuSamples.java')).read_text()
        for term in ('start==last.start','elapsed>=100','elapsed<=60000','clock<=0','hz*(double)elapsed'):
            self.assertIn(term,s)
        self.assertIn('processTicks(target)',source('HostOperations.java'))
    def test_release_not_misrepresented(self):
        for file in (BASE/'plugins').glob('*/plugin.json'):
            spec=json.loads(file.read_text())
            if spec.get('enabled'):
                self.assertEqual(spec['package'],spec['originalPackage'])
                self.assertTrue(spec['migrationState'].startswith('partial'))
