import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("track_manager_common", Path(__file__).resolve().parents[1] / "track_manager_common.py")
track = importlib.util.module_from_spec(spec)
spec.loader.exec_module(track)


class ManagerCommonTest(unittest.TestCase):
    def test_two_scoped_pins_only_and_keep_protocol(self):
        with tempfile.TemporaryDirectory() as f:
            root = Path(f)
            locks = [root / item for item in track.LOCKS]
            existing = root / 'plugins' / 'keep' / 'plugin.json'
            base = {"repository": "yagay/YCommon", "version": "0.13.1", "commit": "a" * 40, "protocol": 1}
            for path in locks + [existing]:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(json.dumps(base))
            track.overlay(root, "b" * 40, "0.13.2")
            for path in locks:
                self.assertEqual(json.loads(path.read_text()), dict(base, version="0.13.2", commit="b" * 40))
            self.assertEqual(json.loads(existing.read_text()), base)

    def test_candidate_must_be_forward_and_keep_contract(self):
        base = {"version": "0.13.1", "apiMajor": 1, "sourceLayout": 1}
        track.compatible(base, dict(base, version="0.13.2"), "0.13.1")
        for candidate, claimed in [(dict(base, version="0.12.5"), "0.13.1"), (dict(base, apiMajor=2), "0.13.1"),
                                   (dict(base, sourceLayout=2), "0.13.1"), (base, "0.13.2"),
                                   (dict(base, version="0.13.1-beta"), "0.13.1")]:
            with self.assertRaises(ValueError):
                track.compatible(base, candidate, claimed)
