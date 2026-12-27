import hashlib,json,sys,tempfile,unittest,zipfile
from pathlib import Path
from unittest.mock import patch
BASE=Path(__file__).resolve().parents[1];sys.path.insert(0,str(BASE))
import tools, upstream, upstream_candidate, release_plugin

class Followthrough(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup);self.base=Path(self.temp.name);self.root=self.base/'plugins'
        tools.create(self.root,'alpha','Alpha','example.alpha',['ROOT']);self.plugin=self.root/'alpha'
    def test_three_way_candidate_does_not_overwrite_and_reports_unmapped(self):
        upstream.configure(self.root,'alpha','example/alpha','main')
        local=self.plugin/'file.txt';local.write_text('one\nLOCAL\nthree\nfour\n')
        upstream.map_file(self.root,'alpha','source.txt','file.txt')
        old=self.base/'old';new=self.base/'new';old.mkdir();new.mkdir()
        for folder,revision,previous in ((old,'1'*40,None),(new,'2'*40,'1'*40)):
            tools.write(folder/'_ysuite_upstream.json',{'plugin':'alpha','repository':'example/alpha','branch':'main','commit':revision,'previousCommit':previous})
        (old/'source.txt').write_text('one\ntwo\nthree\nfour\n');(new/'source.txt').write_text('one\ntwo\nthree\nUPSTREAM\n');(new/'new.bin').write_bytes(b'\0x')
        result=upstream_candidate.candidate(self.root,'alpha',old,new,self.base/'candidate')
        self.assertEqual((result/'files/file.txt').read_text(),'one\nLOCAL\nthree\nUPSTREAM\n')
        self.assertEqual(local.read_text(),'one\nLOCAL\nthree\nfour\n')
        report=tools.read(result/'report.json');self.assertFalse(report['applied']);self.assertEqual({x['status'] for x in report['changes']},{'CLEAN_CANDIDATE','UNMAPPED_REVIEW'})
        (new/'source.txt').write_text('one\nOTHER\nthree\nfour\n')
        conflict=upstream_candidate.candidate(self.root,'alpha',old,new,self.base/'conflict')
        self.assertIn('<<<<<<< suite-local',(conflict/'files/file.txt').read_text());self.assertIn('CONFLICT',{x['status'] for x in tools.read(conflict/'report.json')['changes']})
        with self.assertRaises(ValueError):upstream.map_file(self.root,'alpha','../escape','file.txt')
    def test_release_candidate_hash_and_signer_gate(self):
        apk=self.base/'alpha.apk'
        with zipfile.ZipFile(apk,'w') as z:z.writestr('lib/arm64-v8a/example.so',b'fixture')
        cert='a'*64;signature='Signer #1 certificate SHA-256 digest: '+cert+'\n'
        badging="package: name='example.alpha' versionCode='1' versionName='1.0.0'\n"
        with patch('release_plugin.subprocess.check_output',side_effect=[signature,badging]):
            result=release_plugin.verify(self.root,'alpha',apk,self.base/'release',cert)
        meta=tools.read(result/'plugin-release.json');self.assertEqual(meta['sha256'],hashlib.sha256(apk.read_bytes()).hexdigest());self.assertEqual(meta['certificateSha256'],cert)
        with patch('release_plugin.subprocess.check_output',return_value=signature):
            with self.assertRaises(ValueError):release_plugin.verify(self.root,'alpha',apk,self.base/'wrong','b'*64)
        descriptor=tools.read(self.plugin/'plugin.json');descriptor['migrationState']='partial';tools.write(self.plugin/'plugin.json',descriptor)
        with patch('release_plugin.subprocess.check_output') as call:
            with self.assertRaises(ValueError):release_plugin.verify(self.root,'alpha',apk,self.base/'blocked',cert)
            call.assert_not_called()
    def test_real_dual_sdk_entries_required(self):
        init=next(self.plugin.rglob('PluginApplication.java'));init.write_text(init.read_text().replace('YCommonAndroid.init(', 'unused('))
        with self.assertRaisesRegex(ValueError,'Missing actual Common initialization'):tools.check(self.plugin)
    def test_new_business_and_scope_contracts(self):
        host=BASE/'host/src/main/java/com/yagay/ysuite/dynamic'
        transfer=(host/'HostTransferJobs.java').read_text();self.assertIn('networkAllowed(c,policy)',transfer);self.assertIn('attempts<=item.optInt("maxRetries",3)',transfer)
        self.assertIn('cloud_to_cloud',(host/'HostProviderTransfer.kt').read_text())
        scope=(host/'HookBroker.java').read_text();self.assertIn('ticket.equals(pendingScope.get(key))',scope);self.assertIn('targetExecutionVerified",false',scope)
        media=(host/'HostMediaMirror.java').read_text();self.assertIn('packages.length==1',media);self.assertIn('PLAYBACK_POSITION_UNKNOWN',media);self.assertIn('setActions(0)',media)
        notify=next((BASE/'plugins/ynotify').rglob('NotifyHook.java')).read_text();self.assertIn('nonEditableTree',notify);self.assertIn('FLAG_SECURE',notify)
        nfc=next((BASE/'plugins/ynfc').rglob('ControllerLifecycle.java')).read_text();self.assertIn('initializingEpoch!=epoch',nfc);self.assertNotIn('success=m.getReturnType()==void.class',nfc)
        power=(host/'HostOperations.java').read_text();self.assertIn('isIgnoringBatteryOptimizations(pkg)',power)
    def test_uid_page_trace_and_component_contracts(self):
        host=BASE/'host/src/main/java/com/yagay/ysuite/dynamic';operations=(host/'HostOperations.java').read_text()
        for value in ('processPage','INVALID_CURSOR','rootStrict','result.truncated()','uid_network'):self.assertIn(value,operations)
        uid=(host/'UidNetwork.java').read_text();self.assertIn('mAppUidStatsMap',uid);self.assertIn('limited||counters.isEmpty()',uid)
        capture=(host/'HostLogCaptureService.java').read_text();self.assertIn('perfetto -o - -t 15s',capture);self.assertIn('TRACE_COMPLETED',capture);self.assertIn('redirectErrorStream(!r.trace)',capture)
        ledger=(host/'ComponentLedger.java').read_text();self.assertIn('STATE_CONFLICT',ledger);self.assertIn('INSTALLATION_CHANGED',ledger);self.assertIn('LEDGER_WRITE_FAILED',ledger);self.assertIn('PENDING',ledger)
        self.assertIn('ComponentLedger.pending(this,entry)',(host/'HostActivity.java').read_text())
        self.assertIn('HostCaptureOverlay.restore(this)',(host/'HostAccessibility.java').read_text());self.assertIn('epoch()!=prefs.getLong', (host/'HostCaptureOverlay.java').read_text())
if __name__=='__main__':unittest.main()
