"""Materialize independent original-feature development projects from pinned main source.
Only explicitly ported modules enter the new Gradle build; all originals remain reproducible
by source-inventory tooling, not mislabeled as working ports.
"""
from pathlib import Path
import json, shutil, subprocess, sys
ROOT=Path(__file__).resolve().parent
SRC=Path(sys.argv[1]).resolve()
import tools
PORTS={
"ydiag":["model/Models.kt","service/LogParser.kt"],
"ydownload":["YDownloadRetryPolicy.kt","YDownloadModels.kt"],
"yentrycleaner":["domain/FilterPolicy.java","domain/ComponentStatePolicy.java"],
"yfiles":["ConflictNamePolicy.kt","FileItem.kt"],
"yfloat":["ImageMenuSettings.java","ImageCustomMenuStore.java","TextMenuSettings.java"],
"yminiguard":["BackgroundPlaybackPolicy.java","LockScreenPolicy.java","ConfigKeys.java"],
"ynfc":["NfcControlPolicy.java","CardModel.kt"],
"ynotify":["EventTypes.java","EventRecord.java","CapturePolicy.java"],
"yparam":["data/AppConfig.java"],
"ypower":["DetectionHitState.java"],
"ytaskmanager":["model/Models.kt","model/SystemModels.kt"]
}
for descriptor in sorted(SRC.glob("*/plugin-source.json")):
    info=json.loads(descriptor.read_text());id=info["id"];dest=ROOT/"plugins"/id
    if dest.exists() and tools.read(dest/"plugin.json").get("originalPackage"):
        tools.check(dest)
        continue
    if not dest.exists():
        # Stage the original namespace. Existing migrated ports are preserved on reruns.
        caps=[x for x in info["capabilities"] if x in tools.CAPS]
        if id=="ydownload":caps.append("NETWORK")
        if id=="yfiles" and "ALL_FILES" not in caps:caps.append("ALL_FILES")
        tools.create(ROOT/"plugins",id,info["name"],info["package"],caps)
    spec=tools.read(dest/"plugin.json")
    spec.update({"originCommit":info["originCommit"],"originPaths":info["originPaths"],"migrationState":"partial",
        "originalPackage":info["package"],"originalRuntime":info["runtime"],"originalHooks":info["hooks"]})
    tools.write(dest/"plugin.json",spec)
    java=dest/"app/src/main/java"
    copied=[]
    for name in PORTS[id]:
        matches=[p for p in descriptor.parent.joinpath("source-baseline").rglob(Path(name).name) if str(p).endswith(name) and "/src/main/" in str(p)]
        if len(matches)!=1: raise ValueError((id,name,matches))
        source=matches[0];raw=source.read_text();import re
        package=re.search(r"^package\s+([\w.]+)",raw,re.M).group(1)
        target=java.joinpath(*package.split("."),source.name)
        target.parent.mkdir(parents=True,exist_ok=True)
        if not target.exists():target.write_text(raw)
        copied.append(str(source.relative_to(descriptor.parent/"source-baseline")))
    # Copy original translations and resources except theme files referencing old YUI.
    project=descriptor.parent/"source-baseline"/info["originPaths"][0]/"feature/src/main/res"
    for res in project.glob("values*/strings*.xml"):
        target=dest/"app/src/main/res"/res.parent.name/res.name
        if target.exists():continue
        target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(res,target)
    spec["portedOriginalFiles"]=copied
    tools.write(dest/"plugin.json",spec)
