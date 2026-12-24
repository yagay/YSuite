#!/usr/bin/env python3
"""Separate tested integration, device parity and standalone cutover for the all-extension batch."""
import argparse
import json
from pathlib import Path
import sys
import tomllib


def require(value, explanation):
    if not value:
        raise AssertionError(explanation)


def repo_file(repo, key):
    if not isinstance(key, str) or not key or Path(key).is_absolute() or ".." in Path(key).parts:
        return False
    item = (repo / key).resolve()
    return item.is_relative_to(repo.resolve()) and item.is_file()


def classify(repo, feature, kind, row):
    context = f"{feature}:{kind}"
    status = row.get("status")
    if status == "not_required":
        require(kind == "root", context + " unexpected not_required")
        return True, True
    if status == "not_routed":
        return False, False
    require(status in ("candidate_verified", "device_verified"), context + " unsupported status")
    require(not row.get("trial"), context + " a trial is not feature parity")
    evidence = row.get("evidence")
    require(isinstance(evidence, dict), context + " needs evidence")
    require(repo_file(repo, evidence.get("adapter")), context + " needs the actual host adapter source")
    tests = evidence.get("tests")
    require(isinstance(tests, list) and len(tests) > 0 and all(repo_file(repo, t) for t in tests),
            context + " needs regression tests for the routed behavior")
    if status == "device_verified":
        require(isinstance(evidence.get("device"), str) and evidence["device"].strip(),
                context + " needs physical behavior and scope evidence")
    return True, status == "device_verified"


def verify(repo, require_ready=False, require_candidate=False):
    batch = json.loads((repo/"config/privilege-migration/batch-v1.json").read_text())
    require(batch["schema"] == 1, "Unsupported migration schema")
    rows = batch["extensions"]
    row_by_id = {r["id"]: r for r in rows}
    require(len(row_by_id) == len(rows), "Duplicate migration IDs")
    configs = tomllib.loads((repo/"config/features.toml").read_text())["feature"]
    expected = {s["id"] for s in configs if s.get("standalone_enabled")}
    require(set(row_by_id) == expected, "Standalone package set changed without an updated batch")
    pending_candidate, pending_device, pending_cutover = [], [], []
    for key, row in row_by_id.items():
        folder = repo/"plugins"/key
        plugin = json.loads((folder/"plugin.json").read_text())
        m = plugin["migration"]
        require(row["package"] == plugin["applicationId"], key + ": package changed")
        require(row["hookEntries"] == m["hooks"] and row["scopeHints"] == m["scopes"],
                key + ": standalone hook inventory changed")
        require((row["root"]["status"] == "not_required") == ("ROOT" not in m["capabilities"]),
                key + ": Root inventory changed")
        hook = classify(repo, key, "hook", row["hook"])
        root = classify(repo, key, "root", row["root"])
        if not (hook[0] and root[0]):
            pending_candidate.append(key)
        if not (hook[1] and root[1]):
            pending_device.append(key)
            require(row["keepStandaloneRegistration"], key + ": must keep the standalone path until device parity")
        init = folder/"app/src/main/resources/META-INF/xposed/java_init.list"
        legacy_init = folder/"app/src/main/assets/xposed_init"
        if row["keepStandaloneRegistration"]:
            pending_cutover.append(key)
            require(init.is_file() and init.read_text().splitlines() == m["hooks"],
                    key + ": standalone Hook list must be unchanged")
        else:
            require(all(not path.exists() or not path.read_text().strip() for path in (init, legacy_init)),
                    key + ": legacy Hook entry is still registered")
    print(f"{len(rows)} extension identities checked; {len(pending_candidate)} pending hosted runtime parity")
    print(f"{len(pending_device)} pending physical verification; {len(pending_cutover)} retain standalone registration")
    if require_candidate and pending_candidate:
        print("Not a deliverable managed test batch: "+", ".join(pending_candidate), file=sys.stderr)
        return 1
    if require_ready and (pending_device or pending_cutover):
        print("Not ready to replace standalone registrations: "+", ".join(sorted(set(pending_device + pending_cutover))),
              file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    gate = parser.add_mutually_exclusive_group()
    gate.add_argument("--require-candidate", action="store_true", help="Require full routed feature parity for one test batch")
    gate.add_argument("--require-ready", action="store_true", help="Require physical verification and explicit standalone cutover")
    options = parser.parse_args()
    raise SystemExit(verify(Path(__file__).resolve().parents[1], options.require_ready, options.require_candidate))
