import sys
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from smoke_managed_pages import HOST, matching_center

class SmokeSelectorTests(unittest.TestCase):
    def test_chooses_only_visible_host_nodes(self):
        tree = ET.fromstring(f'''<hierarchy>
            <node package="some.extension" text="Folder access" bounds="[1,1][9,9]"/>
            <node package="{HOST}" text="Folder access" bounds="[8,8][8,8]"/>
            <node package="{HOST}" text="" content-desc="Folder access" bounds="[10,20][30,60]"/>
        </hierarchy>''')
        self.assertEqual(matching_center(tree, ("Folder access",)), (20, 40))
        self.assertIsNone(matching_center(tree, ("NFC status",)))

    def test_value_must_share_host_row_with_its_label(self):
        from smoke_managed_pages import matches_row_value
        tree = ET.fromstring(f'''<hierarchy>
          <node package="{HOST}"><node package="{HOST}" text="Label A" />
            <node package="{HOST}" text="On" /></node>
          <node package="{HOST}"><node package="{HOST}" text="Label B" />
            <node package="{HOST}" text="Off" /></node>
          <node package="foreign"><node package="foreign" text="Label A" />
            <node package="foreign" text="Off" /></node>
        </hierarchy>''')
        self.assertFalse(matches_row_value(tree, ("Label A",), ("Off",)))
        self.assertTrue(matches_row_value(tree, ("Label B",), ("Off",)))
