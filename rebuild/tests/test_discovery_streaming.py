import json, re, subprocess, tempfile, unittest
from pathlib import Path

BASE=Path(__file__).resolve().parents[1]
HOST=BASE/'host/src/main/java/com/yagay/ysuite/dynamic'

class DiscoveryStreaming(unittest.TestCase):
    def test_compact_proc_shell_extracts_exact_fields(self):
        raw=(HOST/'HostOperations.java').read_text().split('private static Result allProcessTicks(){',1)[1].split('private static Result processTicks',1)[0]
        # Java string escapes are JSON-compatible for this fixed script.
        command=''.join(json.loads(x) for x in re.findall(r'"(?:\\.|[^"\\])*"',raw))
        with tempfile.TemporaryDirectory() as temp:
            proc=Path(temp)/'proc';proc.mkdir()
            for pid in (17,99):
                d=proc/str(pid);d.mkdir()
                # stat fields 3..22: utime=14, stime=15, starttime=22
                fields=['S']+[str(i) for i in range(4,23)]
                (d/'stat').write_text(f'{pid} (name with ) parenthesis) '+' '.join(fields)+'\n')
            result=subprocess.run(['sh','-c',command.replace('/proc/',str(proc)+'/')],capture_output=True,text=True,check=True)
            lines=result.stdout.splitlines()
            self.assertEqual(lines[1:],['P|17|22|14|15','P|99|22|14|15'])
    def test_repeat_capture_checks_lifecycle(self):
        h=(HOST/'HostCaptureOverlay.java').read_text()
        for token in ('authorizationPoll','HostAccessibility.current()==null','v.cancelLongPress()','token=UUID.randomUUID()','if(!repeat)MAIN.postDelayed(expiry','revokeUriPermission','Stop floating capture'):
            self.assertIn(token,h)
        self.assertIn('HostCaptureOverlay.revoke(e)',(HOST/'PluginCatalog.java').read_text())
    def test_discovery_scoped_and_fail_open(self):
        s=next((BASE/'plugins/yentrycleaner').rglob('DiscoverySurfaces.java')).read_text()
        for token in ('MATCH_DISABLED_COMPONENTS','Process.myUserHandle().equals(w.getProfile())','com.android.intentresolver','getShareTargets','TILE','SHORTCUT','WIDGET','DIRECT_SHARE','return original'):
            self.assertIn(token,s)
        self.assertIn('DiscoverySurfaces.install(c,handles)',next((BASE/'plugins/yentrycleaner').rglob('ResolverHook.java')).read_text())
    def test_host_only_key_import_and_streaming(self):
        picker=(HOST/'PluginPageActivity.java').read_text()
        self.assertLess(picker.index('HostNetworkOperations.importKey(this,entry,parameter,uri)'),picker.index('grantUriPermission(entry.pkg(),uri,("export_document"'))
        store=(HOST/'network/YFilesNetworkStore.kt').read_text()
        self.assertIn('cipher.encrypt(profile.privateKeyPem)',store)
        self.assertIn('cipher.decrypt(item.optString("privateKeyPem"))',store)
        network=(HOST/'HostNetworkOperations.kt').read_text()
        self.assertIn('finally{temporaryKey?.delete()}',network)
        cloud=(HOST/'cloud/CloudFileProvider.kt').read_text()
        for token in ('suspend fun downloadTo','suspend fun uploadFrom','checkActive()','require(total==expected)','override fun isOneShot()=true','require(input.read()==-1)'):
            self.assertIn(token,cloud)
        host=(HOST/'HostCloudOperations.kt').read_text()
        self.assertIn('p.uploadFrom(created.ref,local.toFile(),expected,::active)',host)
        self.assertIn('Files.move(temp,target)',host)

    def test_pdf_ocr_bounded_and_host_picker(self):
        s=next((BASE/'plugins/yfloat').rglob('LocalPaddlePort.kt')).read_text()
        for token in ('count in 1..10','64L*1024*1024','PdfRenderer','renderer.openPage(pageNumber-1).use','finally{image.recycle()}','finally{temp.delete()}'):
            self.assertIn(token,s)
        self.assertIn('"application/pdf"',(HOST/'PluginPageActivity.java').read_text())
