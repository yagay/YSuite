"""Source-level contracts only: no Android build/device or hook execution."""
from pathlib import Path
import json
import unittest
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
HOST=ROOT/'host/src/main/java/com/yagay/ysuite/dynamic'
def src(p): return p.read_text()
def plugin(id,name): return next((ROOT/'plugins'/id).rglob(name))

class RemainingRuntimeContracts(unittest.TestCase):
    def test_resolver_pass_through_and_original_policy(self):
        s=src(plugin('yentrycleaner','ResolverHook.java'))
        for term in ['queryIntentActivities','IntentClassification.classify','ComponentIdentity.canonicalClassName','FilterPolicy.restoreEmpty','getComponent()','getPackage()','MATCH_DISABLED_COMPONENTS','webKind(info)','getSelector()','return original']:
            self.assertIn(term,s)
        self.assertIn('SHOW_SELECTED',s)
    def test_hook_events_scope_and_identity(self):
        p=src(HOST/'HostHookEventProvider.java')
        for value in ['Binder.getCallingUid()', 'Binder.clearCallingIdentity()', 'Binder.restoreCallingIdentity(identity)','HookBroker.authorizeEvent','entry.systemTargets().contains(target)','rate(uid)','HostEventBroker.publishTo']:
            self.assertIn(value,p)
        broker=src(HOST/'HookBroker.java')
        for value in ['getApplicationInfo(target,0).uid!=uid','MessageDigest.isEqual','catalog.eventEnabled(plugin)','eventToken','e.remove("eventToken")']:
            self.assertIn(value,broker)
    def test_encrypted_journal(self):
        s=src(HOST/'HostEventJournal.java')
        for value in ['AndroidKeyStore','AES/GCM/NoPadding','getNoBackupFilesDir','updateAAD','AtomicFile','TTL','MAX=512,PER_PLUGIN=64','_deliveryId']:
            self.assertIn(value,s)
        b=src(HOST/'HostEventBroker.java')
        for value in ['HostEventJournal.remove(context,event.id())','HostEventJournal.purge','HostEventJournal.read','journal retained','KNOWN.add']:
            self.assertIn(value,b)
        self.assertIn('setPersisted(true)',src(HOST/'HostEventRecoveryJob.java'))
    def test_notify_delivery_and_idempotency(self):
        s=src(plugin('ynotify','NotifyHook.java'))
        self.assertIn('HookEvents',s)
        for term in ('makeText','Snackbar','HeadsUpManager','BubbleController','launchFullScreenIntent'):
            self.assertIn(term,s)
        service=src(plugin('ynotify','PluginService.java'))
        self.assertIn('_deliveryId',service);self.assertIn('markSurfaceBlocking',service)
        self.assertIn('dao.byEventKey(record.eventKey)!=null',src(plugin('ynotify','EventStore.java')))
    def test_system_server_requires_declared_scope(self):
        entry=src(HOST/'hook/DynamicXposedModule.java')
        self.assertIn('onSystemServerStarting',entry)
        broker=src(HOST/'HookBroker.java')
        self.assertIn('plugin.systemTargets().contains(target)',broker)
        self.assertIn('data.optBoolean("allowSystem",false)',broker)
        guard=src(plugin('yminiguard','PlaybackStopHook.java'))
        for term in ('skipStopActivityWhenRemotePlaying','startPausing','setState','Boolean.FALSE.equals(finishing)','selected(c,pkg)','transitions==0||resets==0','if(decisions==0)','armed.clear()'):
            self.assertIn(term,guard)
    def test_rollback_is_confirmed_and_not_destructive(self):
        s=src(HOST/'HostRollback.java')
        for term in ['catalog.inspect(file)','digest(file)','CommonRootCommand.authorized()','pm install -r -d --user current','restored.version()==j.optLong("old")','j.optBoolean("auto")','j.optBoolean("attempted")','j.optBoolean("healthy")']:
            self.assertIn(term,s)
        self.assertNotIn('pm uninstall',s);self.assertNotIn('pm clear',s)
        self.assertIn('Retain + auto rollback',src(HOST/'HostActivity.java'))
    def test_manifests_and_no_false_completion(self):
        attr='{http://schemas.android.com/apk/res/android}name'
        for id,entry in [('yentrycleaner','ResolverHook'),('yminiguard','PlaybackStopHook'),('ynotify','NotifyHook')]:
            root=ET.parse(plugin(id,'AndroidManifest.xml')).getroot()
            metadata={m.attrib[attr]:m.attrib.get('{http://schemas.android.com/apk/res/android}value') for m in root.iter('meta-data')}
            self.assertTrue(metadata['ysuite.plugin.hook'].endswith(entry))
            spec=json.loads(src(ROOT/'plugins'/id/'plugin.json'));self.assertTrue(spec['migrationState'].startswith('partial'));self.assertEqual(spec['package'],spec['originalPackage'])
        ET.parse(ROOT/'host/src/main/AndroidManifest.xml')
