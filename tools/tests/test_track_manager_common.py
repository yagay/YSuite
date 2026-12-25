import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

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

    def test_preview_of_forward_branch_never_downgrades_candidate_pins(self):
        with tempfile.TemporaryDirectory() as f:
            root = Path(f)
            sdk = root / "common"
            main, ahead, app = "a" * 40, "b" * 40, "c" * 40
            stable = {"version": "0.13.2", "apiMajor": 0, "sourceLayout": 1}
            preview = dict(stable, version="0.13.3")
            for rel in track.LOCKS:
                path = root / rel
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(json.dumps(dict(repository="yagay/YCommon", version=preview["version"],
                                                commit=ahead, protocol=1)))
            def git(location, *args):
                if args == ("rev-parse", "HEAD"):
                    return main if location == sdk else app
                if args[0] == "show":
                    return json.dumps(stable if args[1].startswith(main) else preview)
                if args == ("merge-base", "--is-ancestor", main, ahead):
                    return ""
                self.fail(args)
            output = root / "output"
            with patch.object(track, "git", side_effect=git):
                with self.assertRaises(ValueError):
                    track.resolve(root, sdk, output)
                track.resolve(root, sdk, output, allow_pending=True)
            self.assertIn("update=false", output.read_text().splitlines())
            self.assertTrue(all(track.read_lock(root / rel)["commit"] == ahead for rel in track.LOCKS))
