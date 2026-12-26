#!/usr/bin/env python3
"""Do not confuse routable capabilities with acceptance of all existing plugins."""
import argparse
import json
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]


def verify(require_complete=False):
    baseline = {json.loads(p.read_text())["id"] for p in (ROOT/"plugins").glob("*/plugin.json")}
    state = json.loads((ROOT/"config/privilege-migration/capability-cutover.json").read_text())
    if state["schema"] != 1 or set(state["plugins"]) != baseline:
        raise ValueError("Cutover checklist must cover every plugin in this repository")
    pending = []
    for plugin, row in state["plugins"].items():
        if row["missing"] or not row["implemented"] or not row.get("device_evidence"):
            pending.append(plugin)
    print(f"Cutover accepted for {len(baseline)-len(pending)}/{len(baseline)} plugins.")
    if pending:
        print("Still awaiting full behavior or device evidence: " + ", ".join(sorted(pending)))
    return int(bool(pending) and require_complete)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--require-complete", action="store_true")
    args = parser.parse_args()
    sys.exit(verify(args.require_complete))
