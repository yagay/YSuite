import json
from pathlib import Path
import unittest

BASE=Path(__file__).resolve().parents[1]
HOST=BASE/'host/src/main/java/com/yagay/ysuite/dynamic'
def plugin(name,file): return next((BASE/'plugins'/name).rglob(file)).read_text()
def read(file): return (HOST/file).read_text()

class NetworkCloudAssets(unittest.TestCase):
    def test_network_protocols_and_scope(self):
        s=read('HostNetworkOperations.kt')
        for t in ['Protocol.FTP','Protocol.FTPS','Protocol.SFTP','Protocol.SMB','Protocol.WEBDAV','HOST_KEY_CHANGED','pending.key.isChangedKey','catalog.find(entry.pkg())==entry','ALL_FILES','MAX_BYTES','Files.move(tmp,dest)']:
            self.assertIn(t,s)
        self.assertIn('HostNetworkOperations.revoke(e)',read('PluginCatalog.java'))
        self.assertIn('HostNetworkOperations.discardStale',read('HookBroker.java'))

    def test_cloud_routes_match_ui(self):
        h=read('HostOperations.java');p=read('PluginPageActivity.java');u=plugin('yfiles','PluginService.java')
        for op in ['add','forget','list','search','info','mkdir','create','upload','download','delete','rename','copy','move']:
            for text in [h,p,u,read('HostCloudOperations.kt')]:
                self.assertIn('"cloud_'+op+'"',text)
        self.assertIn('HostCloudOperations.revoke(e)',read('PluginCatalog.java'))
        self.assertIn('HostCloudOperations.removePackage',read('HookBroker.java'))
        self.assertIn('cloudPrompt',p)

    def test_cloud_credentials_and_redirects(self):
        s=read('cloud/CloudProfiles.kt');p=read('cloud/CloudFileProvider.kt');h=read('HostCloudOperations.kt')
        for t in ['AndroidKeyStore','AES/GCM/NoPadding','storageScope','commit()','getOrThrow()']:
            self.assertIn(t,s)
        for t in ['raw.url.isHttps','raw.url.host in hosts','Request.Builder().url(url).get()','MAX_FILE_BYTES','www.googleapis.com','api.dropboxapi.com','graph.microsoft.com']:
            self.assertIn(t,p)
        self.assertNotIn('com.yagay.ysuite.common.Outcome',p)
        self.assertIn('followRedirects(false)',h)
        self.assertIn('e.epoch()',h)
        self.assertIn('cancelAll()',h)

    def test_model_port_and_rf_status(self):
        h=read('HostAssetBundle.java')
        self.assertIn('SHA-256',h);self.assertIn('followRedirects(false)',h)
        self.assertIn('asset_fetch',plugin('yfloat','PluginService.java'))
        self.assertIn('hook_status',plugin('ynfc','PluginService.java'))
        self.assertIn('replaceExisting',plugin('ynfc','RfUidHook.java'))

    def test_project_count_and_original_identity(self):
        enabled=[json.loads(p.read_text()) for p in (BASE/'plugins').glob('*/plugin.json')]
        enabled=[p for p in enabled if p['enabled']]
        self.assertEqual(len(enabled),11)
        self.assertTrue(all(p['package']==p['originalPackage'] and 'previewOnly' not in p for p in enabled))
        yfiles=next(p for p in enabled if p['id']=='yfiles')
        self.assertIn('NETWORK',yfiles['capabilities'])
        self.assertTrue(any(p.endswith('CloudFileProvider.kt') for p in yfiles['portedHostBusinessFiles']))
