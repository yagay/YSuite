import unittest
from pathlib import Path
BASE=Path(__file__).resolve().parents[1]
HOST=BASE/'host/src/main/java/com/yagay/ysuite/dynamic'

class BackgroundLifecycle(unittest.TestCase):
    def test_fixed_root_stream_bounded_foreground_and_revocation(self):
        s=(HOST/'HostLogCaptureService.java').read_text()
        for token in ('CommonRootCommand.authorized()','exec timeout 900 logcat -v epoch -T 1','MAX_MS=15*60*1000L','MAX_BYTES=4L*1024*1024','startForeground(NOTIFICATION_ID','START_NOT_STICKY','areNotificationsEnabled()','r.stop("REVOKED")','revokeUriPermission','r.bytes>=r.maxBytes()','INTERRUPTED_PROCESS_EXIT'):
            self.assertIn(token,s)
        self.assertIn('HostLogCaptureService.revoke(e)',(HOST/'PluginCatalog.java').read_text())
        self.assertIn('android:foregroundServiceType="specialUse"',(BASE/'host/src/main/AndroidManifest.xml').read_text())
        self.assertIn('android:exported="false" android:foregroundServiceType="specialUse"',(BASE/'host/src/main/AndroidManifest.xml').read_text())
    def test_import_uses_plugin_scoped_temporary_grant(self):
        p=(HOST/'PluginPageActivity.java').read_text()
        self.assertIn('HostLogCaptureService.completedUri(this,entry)',p)
        self.assertIn('grantUriPermission(entry.pkg(),uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);documentGrants.add(uri)',p)
        importer=next((BASE/'plugins/ydiag').rglob('SnapshotSession.kt')).read_text()
        for token in ('importCapture','root_stream','buffer.size()+n<=limit','writer.markProblem(at)','take(50000)'):
            self.assertIn(token,importer)
    def test_nfc_runtime_evidence_is_epoch_scoped_not_physical_proof(self):
        hook=next((BASE/'plugins/ynfc').rglob('ControllerLifecycle.java')).read_text()
        for token in ('CONTROLLER_INVALIDATED','CONTROLLER_READY_AWAITING_RF','epoch++','chain.proceed()','sequence','OwnNciLifecyclePolicy.fresh'):
            self.assertIn(token,hook)
        rf=next((BASE/'plugins/ynfc').rglob('RfUidHook.java')).read_text()
        self.assertIn('cfg.generation+":"+epoch',rf)
        self.assertIn('!OwnNciLifecyclePolicy.fresh(epoch,lifecycle.epoch())',rf)
        policy=next((BASE/'plugins/ynfc').rglob('OwnNciLifecyclePolicy.java')).read_text()
        self.assertNotIn('SimConfig',policy);self.assertNotIn('HookConfigStore',policy)
        ui=next((BASE/'plugins/ynfc').rglob('PluginService.java')).read_text()
        self.assertIn('sequence<=prefs.getLong("rf_sequence",0)',ui)
    def test_playback_task_cleanup_guard_is_explicit_and_scoped(self):
        s=next((BASE/'plugins/yminiguard').rglob('PlaybackStopHook.java')).read_text()
        for token in ('preserveTaskServices','getDeclaredMethod("cleanUpServices",int.class,android.content.ComponentName.class,android.content.Intent.class)','a.uid/100000==user','a.pkg.equals(component.getPackageName())','shouldRetainArmedProtection','chain.proceed()'):
            self.assertIn(token,s)
        self.assertNotIn('sendSignalQuiet',s)
    def test_cross_provider_copy_has_private_bounded_staging(self):
        s=(HOST/'HostProviderTransfer.kt').read_text()
        for token in ('MAX_TOTAL=128L*1024*1024','items.length() in 1..4','createTempDirectory(context.cacheDir.toPath()','HostNetworkOperations.transfer','HostCloudOperations.transfer','finally{dir.deleteRecursively()}','completed==plan.size','allowed(context,e)'):
            self.assertIn(token,s)
        self.assertNotIn('"cloud_delete"',s);self.assertNotIn('"net_delete"',s)
        self.assertIn('staging:File?',(HOST/'HostNetworkOperations.kt').read_text())
        self.assertIn('staging:File?',(HOST/'HostCloudOperations.kt').read_text())
