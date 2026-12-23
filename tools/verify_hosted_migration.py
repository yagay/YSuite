#!/usr/bin/env python3
"""Check the managed extension batch without treating declared requirements as runtime parity."""
import argparse
import json
from pathlib import Path
import sys
import tomllib

def verify(repo, require_ready=False):
    batch=json.loads((repo/"config/privilege-migration/batch-v1.json").read_text())
    assert batch["schema"]==1
    rows=batch["extensions"]
    row_by_id={r["id"]:r for r in rows}
    assert len(row_by_id)==len(rows)
    configs=tomllib.loads((repo/"config/features.toml").read_text())["feature"]
    expected={s["id"] for s in configs if s.get("standalone_enabled")}
    assert set(row_by_id)==expected
    remaining=[]
    for key,row in row_by_id.items():
        folder=repo/"plugins"/key
        plugin=json.loads((folder/"plugin.json").read_text())
        m=plugin["migration"]
        assert row["package"]==plugin["applicationId"],key
        assert row["hookEntries"]==m["hooks"] and row["scopeHints"]==m["scopes"],key
        assert (row["root"]["status"]=="not_required")==("ROOT" not in m["capabilities"]),key
        assert row["hook"]["status"] in ("not_routed","device_verified"),key
        assert row["root"]["status"] in ("not_routed","not_required","device_verified"),key
        pending=any(row[type]["status"]=="not_routed" for type in ("hook","root"))
        if pending:
            assert row["keepStandaloneRegistration"],key
            init=folder/"app/src/main/resources/META-INF/xposed/java_init.list"
            assert init.read_text().splitlines()==m["hooks"], key+": standalone Hook still needed"
            remaining.append(key)
        else:
            for kind in ("hook","root"):
                if row[kind]["status"]=="device_verified":
                    assert row[kind].get("evidence"),(key,kind,"verification evidence is required")
    print(f"{len(rows)} extension identities checked; {len(remaining)} pending hosted runtime parity")
    if require_ready and remaining:
        print("Not a deliverable managed batch: "+", ".join(remaining),file=sys.stderr)
        return 1
    return 0

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--require-ready",action="store_true")
    options=parser.parse_args()
    raise SystemExit(verify(Path(__file__).resolve().parents[1],options.require_ready))
