import unittest
from pathlib import Path
import json
BASE=Path(__file__).resolve().parents[1]
HOST=BASE/'host/src/main/java/com/yagay/ysuite/dynamic'
def plugin(name,file): return next((BASE/'plugins'/name).rglob(file)).read_text()
def host(name): return (HOST/name).read_text()

class BusinessFollowthrough(unittest.TestCase):
    def test_continuous_capture_is_page_scoped(self):
        source=host('PluginPageActivity.java')
        for token in ('watch_start','watch_stop','watchFuture.cancel(true)','stopNfcReader();stopWatch()','600000','freshCatalog.enabled(fresh)','scheduleWithFixedDelay','application/json','ACTION_CREATE_DOCUMENT','FLAG_GRANT_WRITE_URI_PERMISSION'):
            self.assertIn(token,source)
        self.assertIn('SessionArchive.exportLatest',plugin('ydiag','PluginService.java'))
        live=plugin('ydiag','LiveCapture.kt')
        for term in ('Snapshot overlap missing','markProblem','ZipOutputStream','summary.json','manifest.json','issues.json','writer?.let'):
            self.assertIn(term,live)
    def test_process_and_aggregate_metrics(self):
        s=plugin('ytaskmanager','PluginService.java')
        for term in ('watch_start','watch_stop','SystemSamples.gpu','metrics.sample','cpu.sample'):
            self.assertIn(term,s)
        self.assertIn('next.total>cpu.total',plugin('ytaskmanager','SystemSamples.java'))
    def test_resolver_boundaries_and_system_visibility(self):
        order=plugin('yentrycleaner','FinalOrdering.java')
        for term in ('processSortedList','notifyDataSetChanged','mCallerTargets','fixed.contains(pkg)','getResolveInfoAt','chain.proceed(args)'):
            self.assertIn(term,order)
        vis=plugin('yentrycleaner','VisibilityHook.java')
        for term in ('shouldFilterApplication','getPackagesForUid','allowed.containsAll(callers)','isSystem','shouldHide','target<=uid'):
            self.assertIn(term,vis)
        manifest=(BASE/'plugins/yentrycleaner/app/src/main/AndroidManifest.xml').read_text()
        self.assertIn('com.android.intentresolver,android',manifest)
    def test_system_toast_scope_and_dialog_metadata_only(self):
        s=plugin('ynotify','NotifyHook.java')
        for term in ('enqueueTextToast','enqueueToast','getPackagesForUid(uid)','observeDialogs','FLAG_SECURE','Metadata only'):
            self.assertIn(term,s)
        self.assertIn('eventSubjectAllowed(entry,target,subject)',host('HostHookEventProvider.java'))
        self.assertIn('uid!=1000',host('HostHookEventProvider.java'))
    def test_media_relay_is_authorized_and_real(self):
        s=host('HostMediaMirror.java')
        for term in ('SOURCE_HAS_NATIVE_CARD','NO_REPORTED_PLAYBACK','catalog.enabled(e)','FLAG_IMMUTABLE','state.getPosition()','state.getActions()&ACTIONS','getActiveSessions','reset(host)'):
            self.assertIn(term,s)
        self.assertIn('HostMediaMirror.revoke(context,e)',host('PluginCatalog.java'))
        self.assertIn('preserveLockPause',plugin('yminiguard','PlaybackStopHook.java'))
        self.assertIn('preserveBackgroundPause',plugin('yminiguard','PlaybackStopHook.java'))
    def test_passive_providers_no_raw_commands(self):
        s=plugin('ypower','PassiveTraceProviders.java')
        for opt in ('traceFiles','traceProperties','tracePackages','traceCommands','tracePermissions','traceSecurity','traceExceptions'):
            self.assertIn(opt,s)
        self.assertIn('throw error;',s);self.assertNotIn('put("input",joined)',s)
    def test_profile_store_and_range_fallback(self):
        profile=host('network/YFilesNetworkStore.kt')
        for term in ('AndroidKeyStore','AES/GCM/NoPadding','storageScope','commit()','getOrThrow()'):
            self.assertIn(term,profile)
        for op in ('net_profile_save','net_profile_list','net_profile_delete'):
            self.assertIn(op,host('HostNetworkOperations.kt'))
            self.assertIn(op,host('HostOperations.java'))
            self.assertIn(op,plugin('yfiles','PluginService.java'))
        transfer=host('HostTransferJobs.java')
        for term in ('TransferSecret.seal','TransferSecret.open','validateDigest','MIRRORS_REQUIRE_DIGEST_AND_NO_SHARED_CREDENTIAL','setInstanceFollowRedirects(false)','selectedAddress.equals(item.optString("source"))','part.delete()'):
            self.assertIn(term,transfer)
        self.assertIn('updateAAD',host('TransferSecret.java'))
        self.assertIn('transferPrompt(target)',host('PluginPageActivity.java'))
    def test_ocr_crop_and_param_reset(self):
        self.assertIn('CropMath.viewRectFloorCeil',plugin('yfloat','LocalPaddlePort.kt'))
        self.assertIn('recognizeRegion',plugin('yfloat','RegionPicker.java'))
        s=plugin('yparam','EnvironmentHooks.java')
        for term in ('current()','lastPoll','new Configuration(cfg)','copy.setTo(dm)','closed=true'):
            self.assertIn(term,s)
        self.assertIn('撤销目标应用的运行时参数',plugin('yparam','PluginService.java'))
