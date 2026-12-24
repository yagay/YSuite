import sys
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verify_hosted_migration import classify


class HostedMigrationStatusTest(unittest.TestCase):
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
