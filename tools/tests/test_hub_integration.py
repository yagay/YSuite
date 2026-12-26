import subprocess
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT=Path(__file__).resolve().parents[2]
HOST=ROOT/'plugin-host'
NS='{http://schemas.android.com/apk/res/android}'
ACTIVITY='com.yagay.YagaYHub.HubActivity'
SERVICE='com.yagay.YagaYHub.ArtifactDownloadService'

class IntegrationTest(unittest.TestCase):
    def test_manager_owned_entry_not_plugin_and_nonexported_service(self):
        m=ET.parse(HOST/'src/main/AndroidManifest.xml').getroot()
        a=next(x for x in m.findall('application/activity') if x.get(NS+'name')==ACTIVITY)
        self.assertEqual(a.get(NS+'exported'),'false')
        self.assertEqual(a.findall('intent-filter'),[])
        s=next(x for x in m.findall('application/service') if x.get(NS+'name')==SERVICE)
        self.assertEqual(s.get(NS+'exported'),'false')
        self.assertEqual(s.get(NS+'foregroundServiceType'),'dataSync')
        receivers=m.findall('application/receiver')
        self.assertEqual([x.get(NS+'name') for x in receivers], ['.SuitePackRemovalReceiver'])
        rx,=receivers
        self.assertEqual(rx.get(NS+'exported'),'false')
        self.assertEqual([x.get(NS+'name') for x in rx.findall('intent-filter/action')],
                         ['android.intent.action.PACKAGE_FULLY_REMOVED'])
        self.assertEqual([x.get(NS+'scheme') for x in rx.findall('intent-filter/data')], ['package'])

    def test_scoped_build_selection(self):
        result=subprocess.run(['python3',str(ROOT/'tools/plugin_manager.py'),'list'],cwd=ROOT,text=True,capture_output=True)
        self.assertEqual(result.returncode,0,result.stderr)
        host=(HOST/'src/main/java/com/yagay/YagaYHub/HubActivity.kt').read_text()
        self.assertIn('onlyArtifact = app.scopedArtifact',host)
        self.assertIn('name != scope',host)
        self.assertIn('expectedSuitePackage(context, owner, repo, artifactName)',host)
        self.assertNotIn('GITHUB_OAUTH_CLIENT_SECRET',host)

if __name__=='__main__': unittest.main()
