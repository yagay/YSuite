#!/usr/bin/env python3
"""Build-only inventory for artifact publication, never a plugin discovery allowlist."""
from pathlib import Path
import json, sys
from plugin_manager import ROOT, inventory

def builds(root):
    return [
        {"name": p["name"], "package": p["applicationId"], "artifact": p["id"] + "-arm64-debug"}
        for p in inventory(root)
    ]

if __name__ == "__main__":
    dest=Path(sys.argv[1])
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text(json.dumps({"schema":1,"builds":builds(ROOT)}, ensure_ascii=False),encoding="utf-8")
