from pathlib import Path
import unittest,json,re,xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
class Ports(unittest.TestCase):
    def setUp(self):
        self.ports=[p for p in (ROOT/'plugins').glob('*/plugin.json') if json.loads(p.read_text()).get('originalPackage')]
    def test_all_original_plugins_have_preview_project(self):
        self.assertEqual(len(self.ports),11)
        for path in self.ports:
            spec=json.loads(path.read_text())
            self.assertTrue(spec['previewOnly'])
            self.assertNotEqual(spec['originalPackage'],spec['package'])
            self.assertTrue(spec['portedOriginalFiles'])
            self.assertTrue((path.parent/'app/build.gradle').exists())
    def test_no_legacy_source_imports(self):
        for path in self.ports:
            for path in (path.parent/'app/src/main/java').rglob('*'):
                if path.suffix in ('.kt','.java'):
                    self.assertIsNone(re.search(r'com\.yagay\.(?:suite\.api|yui\.)',path.read_text()),str(path))
    def test_all_pages_are_actual_native_ports(self):
        for p in self.ports:
            spec=json.loads(p.read_text())
            sources=list((p.parent/'app/src/main/java').rglob('PluginService.java'))
            self.assertEqual(len(sources),1)
            text=sources[0].read_text()
            self.assertIn('new PluginForm(context)',text)
            self.assertNotIn('SDK: ',text)
            self.assertEqual(spec['common'],'1.0.0-rc.2')
            self.assertEqual(spec['suiteSdk'],'1.0.0-alpha.1')
    def test_xml_and_original_string_references(self):
        for p in self.ports:
            main=p.parent/'app/src/main';strings=set()
            for xml in main.rglob('*.xml'):
                tree=ET.parse(xml)
                if xml.parent.name=='values':
                    strings.update(e.attrib['name'] for e in tree.getroot() if e.tag=='string')
            for src in (main/'java').rglob('*'):
                if src.suffix in ('.java','.kt'):
                    refs=set(re.findall(r'\bR\.string\.(\w+)',src.read_text()))
                    self.assertFalse(refs-strings,(src,refs-strings))
    def test_one_xposed_entry_and_real_param_hook(self):
        entries=(ROOT/'host/src/main/resources/META-INF/xposed/java_init.list').read_text().splitlines()
        self.assertEqual(entries,['com.yagay.ysuite.dynamic.hook.DynamicXposedModule'])
        hook=ROOT/'plugins/yparam/app/src/main/java/com/yagay/yparam/hook/EnvironmentHooks.java'
        self.assertIn('module.hooks().subscribe',hook.read_text())
        self.assertIn('unhook()',hook.read_text())
        self.assertTrue((ROOT/'plugins/yparam/app/src/main/java/com/yagay/yparam/hook/ParamHook.java').exists())
        for p in self.ports:self.assertFalse(list((p.parent/'app/src/main').rglob('java_init.list')))
if __name__=='__main__':unittest.main()
