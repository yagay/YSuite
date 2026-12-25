import sys
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verify_hosted_migration import classify, verify


class HostedMigrationStatusTest(unittest.TestCase):
    def test_cutover_cannot_be_claimed_while_legacy_init_still_exists(self):
        from shutil import copytree, copyfile
        source = Path(__file__).resolve().parents[2]
        with TemporaryDirectory() as tmp:
            repo = Path(tmp)
            (repo / "config").mkdir()
            copyfile(source / "config/features.toml", repo / "config/features.toml")
            copytree(source / "config/privilege-migration", repo / "config/privilege-migration")
            import json
            plan = repo / "config/privilege-migration/batch-v1.json"
            batch = json.loads(plan.read_text())
            adapter = repo / "verified.java"
            adapter.write_text("adapter")
            for row in batch["extensions"]:
                key = row["id"]
                to = repo / "plugins" / key
                init = to / "app/src/main/resources/META-INF/xposed/java_init.list"
                init.parent.mkdir(parents=True)
                copyfile(source / "plugins" / key / "plugin.json", to / "plugin.json")
                init.write_text("\n".join(row["hookEntries"]))
                row["keepStandaloneRegistration"] = False
                for kind in ("hook", "root"):
                    if row[kind]["status"] != "not_required":
                        row[kind] = {"status": "device_verified", "evidence": {
                            "adapter": "verified.java", "tests": ["verified.java"], "device": "Pass"
                        }}
            plan.write_text(json.dumps(batch))
            with self.assertRaisesRegex(AssertionError, "legacy.*still registered"):
                verify(repo, require_ready=True)

    def test_partial_trial_never_counts(self):
        with TemporaryDirectory() as tmp:
            repo = Path(tmp)
            row = {"status": "not_routed", "trial": "compiled experiment"}
            self.assertEqual(classify(repo, "ydiag", "hook", row), (False, False))

    def test_signed_batch_and_device_parity_are_different(self):
        with TemporaryDirectory() as tmp:
            repo = Path(tmp)
            for name in ["Adapter.java", "MigrationTest.java"]:
                (repo / name).write_text("source")
            evidence = {"adapter": "Adapter.java", "tests": ["MigrationTest.java"]}
            self.assertEqual(classify(repo, "ydiag", "hook", {
                "status": "candidate_verified", "evidence": evidence
            }), (True, False))
            evidence["device"] = "Scope/restart checked on reference test phone; observations matched."
            self.assertEqual(classify(repo, "ydiag", "hook", {
                "status": "device_verified", "evidence": evidence
            }), (True, True))

    def test_complete_claim_requires_sources_and_tests(self):
        with TemporaryDirectory() as tmp:
            repo = Path(tmp)
            with self.assertRaises(AssertionError):
                classify(repo, "ydiag", "hook", {"status": "candidate_verified", "evidence": {"run": "green"}})
            with self.assertRaises(AssertionError):
                classify(repo, "ydiag", "hook", {"status": "candidate_verified", "evidence": {
                    "adapter": "../not-a-repo-source", "tests": ["missing"]
                }})
            with self.assertRaises(AssertionError):
                classify(repo, "ydiag", "hook", {"status": "not_required"})


if __name__ == "__main__":
    unittest.main()
