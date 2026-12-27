import json, os, subprocess, tempfile, unittest
from pathlib import Path

BASE=Path(__file__).resolve().parents[1]

class BuildFollowthrough(unittest.TestCase):
    def test_independent_build_failure_does_not_skip_later_plugin(self):
        # Isolated mocked runner: verifies orchestration only, never compiles Android.
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp); root=p/'rebuild';root.mkdir();common=p/'common';common.mkdir()
            (root/'build-all.sh').write_bytes((BASE/'build-all.sh').read_bytes())
            (root/'common.lock.json').write_text(json.dumps({'commit':'fixture','version':'fixture'}))
            (common/'common-version.json').write_text('{"version":"fixture"}')
            (root/'tools.py').write_text("""
import sys
from pathlib import Path
if sys.argv[1]=='plan': print('["a","b"]')
if sys.argv[1]=='build':
    if sys.argv[2]=='a': sys.exit(7)
    p=Path(__file__).parent/'plugins/b/app/build/outputs/apk/debug'
    p.mkdir(parents=True); (p/'b.apk').touch()
""")
            bin=p/'bin';bin.mkdir()
            (bin/'git').write_text('#!/bin/sh\ncase "$*" in *rev-parse*) echo fixture;; esac\n')
            (bin/'gradle').write_text('#!/bin/sh\ncase "$*" in *:host:assembleDebug*) exit 3;; esac\nexit 0\n')
            for f in bin.iterdir(): f.chmod(0o755)
            result=subprocess.run(['bash',str(root/'build-all.sh'),str(common)],capture_output=True,text=True,env={**os.environ,'PATH':str(bin)+':'+os.environ['PATH']})
            self.assertNotEqual(result.returncode,0)
            self.assertEqual(json.loads((root/'build-results.json').read_text()),{'common':'PASSED','plugin-sdk':'PASSED','host':'FAILED','a':'FAILED','b':'PASSED'})

    def test_nfc_readonly_diagnostics_and_network_search_scope(self):
        source=next((BASE/'plugins/ynfc').rglob('PluginService.java')).read_text()
        self.assertIn('NciHalTrace.INSTANCE.summarize',source)
        self.assertIn('requestData("hal","read_logcat","")',source)
        host=next((BASE/'host').rglob('HostNetworkOperations.kt')).read_text()
        self.assertIn('absolute.startsWith(base+"/")',host)
        self.assertIn('localPath.startsWith(path+"/")',host)
