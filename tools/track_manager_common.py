#!/usr/bin/env python3
"""Validate and update only the manager and new-plugin fixture's YCommon pins."""
import argparse
import json
from pathlib import Path
import re
import subprocess

LOCKS = ("plugin-host/ycommon.lock.json", "templates/plugin/common.lock.json")
SHA = r"[0-9a-f]{40}"


def version(value):
    if not isinstance(value, str) or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", value):
        raise ValueError("Expected a numeric stable YCommon version")
    return tuple(map(int, value.split(".")))


def compatible(previous, candidate, claimed):
    if previous["version"] != claimed:
        raise ValueError("Pinned version does not match its YCommon commit")
    if any(previous.get(field) is None or previous[field] != candidate.get(field)
           for field in ("apiMajor", "sourceLayout")):
        raise ValueError("YCommon API major or layout changed; migrate manually")
    if version(candidate["version"]) < version(previous["version"]):
        raise ValueError("YCommon candidate version would go backwards")


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args], text=True).strip()


def read_lock(path):
    lock = json.loads(path.read_text())
    if (lock["repository"] != "yagay/YCommon" or lock["protocol"] != 1
            or not re.fullmatch(SHA, lock["commit"])):
        raise ValueError(f"Unsupported YCommon lock: {path}")
    version(lock["version"])
    return lock


def overlay(root, sha, ver):
    if not re.fullmatch(SHA, sha):
        raise ValueError("Expected an immutable YCommon commit SHA")
    locks = {root / rel: read_lock(root / rel) for rel in LOCKS}
    for lock in locks.values():
        if version(ver) < version(lock["version"]):
            raise ValueError("YCommon candidate version would go backwards")
    for path, lock in locks.items():
        path.write_text(json.dumps(dict(lock, version=ver, commit=sha), indent=2) + "\n")


def resolve(root, sdk, output, allow_pending=False):
    base = git(root, "rev-parse", "HEAD")
    ref = git(sdk, "rev-parse", "HEAD")
    candidate = json.loads(git(sdk, "show", f"{ref}:common-version.json"))
    pins = [read_lock(root / rel) for rel in LOCKS]
    pending = False
    for pin in pins:
        previous = json.loads(git(sdk, "show", f"{pin['commit']}:common-version.json"))
        if allow_pending and version(previous["version"]) > version(candidate["version"]):
            if previous["version"] != pin["version"]:
                raise ValueError("Pinned candidate does not match its metadata")
            compatible(candidate, previous, candidate["version"])
            git(sdk, "merge-base", "--is-ancestor", ref, pin["commit"])
            pending = True
        else:
            compatible(previous, candidate, pin["version"])
            git(sdk, "merge-base", "--is-ancestor", pin["commit"], ref)
    if pending:
        print("The preview branch already pins a verified newer Common candidate; not proposing a downgrade.")
    with output.open("a") as stream:
        for key, value in dict(base=base, sdk=ref, version=candidate["version"],
                               update=str(not pending and any(pin["commit"] != ref for pin in pins)).lower()).items():
            print(f"{key}={value}", file=stream)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path.cwd())
    sub = parser.add_subparsers(dest="command", required=True)
    plan = sub.add_parser("resolve")
    plan.add_argument("sdk", type=Path)
    plan.add_argument("output", type=Path)
    plan.add_argument("--allow-pending", action="store_true")
    edit = sub.add_parser("overlay")
    edit.add_argument("sha")
    edit.add_argument("version")
    args = parser.parse_args()
    if args.command == "resolve":
        resolve(args.root, args.sdk, args.output, args.allow_pending)
    else:
        overlay(args.root, args.sha, args.version)
