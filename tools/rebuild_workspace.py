#!/usr/bin/env python3
"""Source-only migration workspace for the new YSuite runtime.

Never registers a runtime plugin, creates a placeholder APK, or changes a Git ref.
The source snapshots intentionally remain outside the production Gradle graph.
"""
from __future__ import annotations
import argparse
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import tarfile
import tempfile
import tomllib

ID = re.compile(r"[a-z][a-z0-9-]{0,63}\Z")
COMMIT = re.compile(r"[0-9a-f]{40}\Z")
PACKAGE = re.compile(r"[a-zA-Z][\w]*(?:\.[a-zA-Z][\w]*)+\Z", re.ASCII)
LEGACY = re.compile(r"\b(?:com\.yagay\.suite\.|com\.yagay\.ysuite\.(?:core|feature)\.|com\.github\.yagay\.YSuite:)")

def require(ok, message):
    if not ok:
        raise ValueError(message)

def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args])

def pin(repo, ref):
    result = git(repo, "rev-parse", "--verify", ref + "^{commit}").decode().strip()
    require(COMMIT.fullmatch(result), "Invalid commit")
    return result

def safe_id(value):
    require(isinstance(value, str) and ID.fullmatch(value), "Invalid plugin ID")
    return value

def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as f:
        tmp = Path(f.name)
        json.dump(value, f, indent=2, ensure_ascii=False, sort_keys=True)
        f.write("\n")
    os.replace(tmp, path)

def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))

def child(root, plugin):
    p = root / safe_id(plugin)
    require(not p.is_symlink(), "Plugin directory is a symlink")
    return p

def extract(repo, commit, source, destination):
    require(not source.startswith("/") and ".." not in PurePosixPath(source).parts, "Invalid source")
    data = git(repo, "archive", "--format=tar", commit, source)
    with tarfile.open(fileobj=io.BytesIO(data)) as archive:
        for member in archive:
            path = PurePosixPath(member.name)
            require(not path.is_absolute() and ".." not in path.parts and (member.isdir() or member.isfile()),
                    "Unsafe source archive member")
            target = destination.joinpath(*path.parts)
            if member.isdir():
                target.mkdir(parents=True, exist_ok=True)
            else:
                target.parent.mkdir(parents=True, exist_ok=True)
                require(not target.exists(), f"Duplicate source {member.name}")
                with archive.extractfile(member) as reader, target.open("wb") as out:
                    shutil.copyfileobj(reader, out)
                target.chmod(member.mode & 0o777)

def inventory(root):
    if not root.exists():
        return []
    result = []
    for folder in sorted(root.iterdir()):
        if not folder.is_dir() or folder.name.startswith("."):
            continue
        require(not folder.is_symlink(), "Plugin directory is a symlink")
        meta = folder / "plugin-source.json"
        require(meta.is_file() and not meta.is_symlink(), f"Missing metadata: {folder.name}")
        spec = read_json(meta)
        require(spec["id"] == safe_id(folder.name), "Descriptor ID mismatch")
        result.append(spec)
    ids = [x["package"].lower() for x in result]
    require(len(set(ids)) == len(ids), "Duplicate package identity")
    return result

def scan(source):
    hashes, legacy_files = {}, []
    languages = 0
    for path in sorted(source.rglob("*")):
        require(not path.is_symlink(), f"Symlink in source: {path}")
        if not path.is_file():
            continue
        raw = path.read_bytes()
        rel = path.relative_to(source).as_posix()
        hashes[rel] = hashlib.sha256(raw).hexdigest()
        if path.suffix in (".kt", ".java"):
            languages += 1
        if path.suffix in (".kt", ".java", ".gradle", ".kts", ".xml"):
            if LEGACY.search(raw.decode("utf-8", errors="replace")):
                legacy_files.append(rel)
    return {"files": hashes, "javaKotlin": languages, "legacyReferences": legacy_files}

def sdk_lock(common, ref):
    commit = pin(common, ref)
    info = json.loads(git(common, "show", commit + ":common-version.json"))
    require(info["apiMajor"] == 1 and info["sourceLayout"] == 2, "YCommon 1.x source layout required")
    return {"repository": "yagay/YCommon", "commit": commit,
            "version": info["version"], "apiMajor": info["apiMajor"]}

def stage(repo, source_ref, common, common_ref, root):
    """Atomically create all source workspaces from exactly one Git snapshot."""
    require(not root.exists(), "Workspace already exists; refusing to overwrite")
    commit = pin(repo, source_ref)
    lock = sdk_lock(common, common_ref)
    features = tomllib.loads(git(repo, "show", commit + ":config/features.toml").decode())["feature"]
    root.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=root.parent, prefix=".stage-") as tmp:
        dest = Path(tmp) / "plugins"
        dest.mkdir()
        for feature in features:
            plugin = safe_id(feature["id"])
            project = PurePosixPath(feature["project_dir"])
            require(len(project.parts) == 3 and project.parts[0] == "apps" and project.parts[2] == "feature",
                    "Unexpected original project path")
            folder = child(dest, plugin)
            folder.mkdir()
            source_paths = [str(project.parent)]
            # Discover the original project-specific next subtree from Git, not a hardcoded plugin list.
            names = git(repo, "ls-tree", "-d", "--name-only", commit, f"next/feature/{plugin}").decode().splitlines()
            source_paths.extend(names)
            for source_path in source_paths:
                extract(repo, commit, source_path, folder / "source-baseline")
            report = scan(folder / "source-baseline")
            write_json(folder / "source-inventory.json", report)
            write_json(folder / "plugin-source.json", {
                "id": plugin, "name": feature["name"], "package": feature["standalone_package"],
                "sourceEnabled": True, "state": "unported", "originCommit": commit,
                "originPaths": source_paths, "common": lock, "suitePluginApiRequired": 1,
                "entryActivity": feature["entry_activity"], "runtime": feature["runtime"],
                "capabilities": feature.get("capabilities", []), "hooks": feature.get("hooks", []),
                "legacyReferences": len(report["legacyReferences"]), "javaKotlin": report["javaKotlin"],
                "upstream": None,
            })
        inventory(dest)
        dest.rename(root)
    return inventory(root)

def create(root, plugin, name, package, common, common_ref):
    path = child(root, plugin)
    require(not path.exists(), "Plugin already exists")
    require(PACKAGE.fullmatch(package), "Invalid package")
    require(bool(name.strip()) and len(name) <= 80, "Invalid name")
    require(all(s["package"].lower() != package.lower() for s in inventory(root)), "Duplicate package")
    lock = sdk_lock(common, common_ref)
    root.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=root, prefix=".new-") as tmp:
        staging = Path(tmp) / plugin
        staging.mkdir()
        (staging / "source-baseline").mkdir()
        write_json(staging / "plugin-source.json", {
            "id": plugin, "name": name, "package": package, "sourceEnabled": True,
            "state": "unported", "originCommit": None, "originPaths": [], "common": lock,
            "suitePluginApiRequired": 1, "upstream": None
        })
        write_json(staging / "source-inventory.json", scan(staging / "source-baseline"))
        staging.rename(path)

def configure(root, plugin, enabled=None, upstream=None):
    path = child(root, plugin) / "plugin-source.json"
    require(path.is_file() and not path.is_symlink(), "Plugin not found")
    data = read_json(path)
    if enabled is not None:
        data["sourceEnabled"] = enabled
    if upstream is not None:
        repo, branch, commit = upstream
        require(re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo), "Invalid upstream repository")
        require(re.fullmatch(r"[A-Za-z0-9_./-]+", branch) and ".." not in branch, "Invalid branch")
        require(COMMIT.fullmatch(commit), "Upstream commit must be pinned")
        data["upstream"] = {"repository": repo, "branch": branch, "commit": commit}
    write_json(path, data)

def remove(root, plugin, destination):
    """Move entire project to caller-selected archive; never recursively delete."""
    path = child(root, plugin)
    require(path.is_dir() and (path / "plugin-source.json").is_file(), "Plugin not found")
    destination = destination.resolve()
    require(destination != root.resolve() and root.resolve() not in destination.parents,
            "Archive must be outside managed workspace")
    require(not destination.exists(), "Archive already exists")
    destination.parent.mkdir(parents=True, exist_ok=True)
    path.rename(destination)

def restore(root, plugin, source):
    source = source.resolve()
    require(source.is_dir() and (source / "plugin-source.json").is_file(), "Archive not found")
    data = read_json(source / "plugin-source.json")
    require(data["id"] == plugin, "Archive ID mismatch")
    path = child(root, plugin)
    require(not path.exists(), "Plugin already exists")
    require(all(x["package"].lower() != data["package"].lower() for x in inventory(root)), "Duplicate package")
    root.mkdir(parents=True, exist_ok=True)
    source.rename(path)

def verify(root):
    specs = inventory(root)
    for spec in specs:
        folder = child(root, spec["id"])
        report = read_json(folder / "source-inventory.json")
        require(scan(folder / "source-baseline") == report, "Source baseline changed: " + spec["id"])
    return specs

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--workspace", type=Path, required=True)
    s = p.add_subparsers(dest="command", required=True)
    q = s.add_parser("stage")
    q.add_argument("--suite", type=Path, required=True)
    q.add_argument("--source-ref", default="origin/main")
    q.add_argument("--common", type=Path, required=True)
    q.add_argument("--common-ref", default="HEAD")
    q = s.add_parser("create")
    q.add_argument("id")
    q.add_argument("--name", required=True)
    q.add_argument("--package", required=True)
    q.add_argument("--common", type=Path, required=True)
    q.add_argument("--common-ref", default="HEAD")
    for cmd in ("enable", "disable", "remove", "restore", "upstream"):
        q = s.add_parser(cmd)
        q.add_argument("id")
        if cmd in ("remove", "restore"):
            q.add_argument("archive", type=Path)
        if cmd == "upstream":
            q.add_argument("repository")
            q.add_argument("branch")
            q.add_argument("commit")
    s.add_parser("list")
    s.add_parser("verify")
    a = p.parse_args()
    root = a.workspace.resolve()
    if a.command == "stage":
        value = stage(a.suite, a.source_ref, a.common, a.common_ref, root)
    elif a.command == "create":
        value = create(root, a.id, a.name, a.package, a.common, a.common_ref)
    elif a.command in ("enable", "disable"):
        value = configure(root, a.id, enabled=a.command == "enable")
    elif a.command == "remove":
        value = remove(root, a.id, a.archive)
    elif a.command == "restore":
        value = restore(root, a.id, a.archive)
    elif a.command == "upstream":
        value = configure(root, a.id, upstream=(a.repository, a.branch, a.commit))
    else:
        value = verify(root) if a.command == "verify" else inventory(root)
    if value is not None:
        print(json.dumps(value, ensure_ascii=False, indent=2))

if __name__ == "__main__":
    main()
