import copy
import sys
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT))
from verify_manifest_contract import check_manifest

class MergedManifestContract(unittest.TestCase):
    def setUp(self):
        self.spec={'package':'com.yagay.sample','id':'sample','common':'1.0.0-rc.2','capabilities':['ROOT']}
        m=('manifest',)
        a=m+('application',)
        s=a+('service',)
        local=self.spec['package']+'.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
        self.nodes=[
            ((), 'manifest', {'package':self.spec['package']}),
            (m, 'permission', {'name':local,'protectionLevel':2}),
            (m, 'uses-permission', {'name':local}),
            (a, 'receiver', {'name':'androidx.profileinstaller.ProfileInstallReceiver','exported':True,'permission':'android.permission.DUMP'}),
            (a, 'provider', {'name':'androidx.startup.InitializationProvider','exported':False}),
            (a, 'service', {'name':'sample.PluginService','exported':True,'permission':'com.yagay.ysuite.plugin.HOST'}),
            (s+('intent-filter',), 'action', {'name':'com.yagay.ysuite.plugin.BIND'}),
            (s, 'meta-data', {'name':'ysuite.plugin.id','value':'sample'}),
            (s, 'meta-data', {'name':'ysuite.plugin.api','value':1}),
            (s, 'meta-data', {'name':'ysuite.plugin.common','value':self.spec['common']}),
            (s, 'meta-data', {'name':'ysuite.plugin.capabilities','value':'ROOT'}),
            (a, 'service', {'name':'androidx.room.MultiInstanceInvalidationService','exported':False}),
        ]
    def test_merged_androidx_components_are_compatible(self):
        check_manifest(self.nodes,self.spec)
    def test_real_device_permission_rejected(self):
        self.nodes.append((('manifest',),'uses-permission',{'name':'android.permission.INTERNET'}))
        with self.assertRaises(AssertionError):check_manifest(self.nodes,self.spec)
    def test_non_signature_local_permission_rejected(self):
        self.nodes[1][2]['protectionLevel']=0
        with self.assertRaises(AssertionError):check_manifest(self.nodes,self.spec)
    def test_unknown_receiver_or_unprotected_profile_rejected(self):
        for fields in ({'name':'sample.OtherReceiver'},{'permission':None}):
            nodes=copy.deepcopy(self.nodes);nodes[3][2].update(fields)
            with self.assertRaises(AssertionError):check_manifest(nodes,self.spec)
    def test_exported_room_rejected(self):
        self.nodes[-1][2]['exported']=True
        with self.assertRaises(AssertionError):check_manifest(self.nodes,self.spec)
    def test_host_validation_preserves_narrow_security_boundary(self):
        host=(ROOT/'host/src/main/java/com/yagay/ysuite/dynamic/PluginCatalog.java').read_text()
        for expected in ('PermissionInfo.PROTECTION_SIGNATURE','trusted.equals(signers(info))','android.permission.DUMP','ROOM_SERVICE.equals(service.name)&&!service.exported','PLUGIN_REQUESTS_DEVICE_PERMISSION','EXPORTED_PROVIDER','INDEPENDENT_XPOSED_ENTRY','scanReport'):
            self.assertIn(expected,host)
