#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
COMMON="$(cd "${1:?YCommon checkout path required}" && pwd)"
REPORT="$ROOT/build-results.json"
rm -f "$REPORT"
python3 - "$ROOT" "$COMMON" <<'PY'
import json, subprocess, sys
from pathlib import Path
root, common = map(Path,sys.argv[1:])
lock=json.loads((root/'common.lock.json').read_text())
assert subprocess.check_output(['git','-C',str(common),'rev-parse','HEAD'],text=True).strip()==lock['commit']
assert not subprocess.check_output(['git','-C',str(common),'status','--porcelain','--untracked-files=no'],text=True).strip()
assert json.loads((common/'common-version.json').read_text())['version']==lock['version']
PY
python3 "$ROOT/tools.py" check
PLAN="$(python3 "$ROOT/tools.py" plan)"
STATUS="$(mktemp)"
trap 'rm -f "$STATUS"' EXIT
record() { printf '%s\t%s\n' "$1" "$2" >> "$STATUS"; }
finish() {
  python3 - "$STATUS" "$REPORT" "$PLAN" <<'PY'
import json, sys
from pathlib import Path
status, report, plan = sys.argv[1:]
out = dict(line.split('\t',1) for line in Path(status).read_text().splitlines())
for name in ['common','plugin-sdk','host',*json.loads(plan)]:
    out.setdefault(name,'NOT_RUN')
Path(report).write_text(json.dumps(out,indent=2)+'\n')
print(json.dumps(out,indent=2))
raise SystemExit(0 if all(v=='PASSED' for v in out.values()) else 1)
PY
}
if gradle -p "$COMMON/common-build" :core:publishAllPublicationsToSdkLocalRepository :ui:publishAllPublicationsToSdkLocalRepository :services:publishAllPublicationsToSdkLocalRepository :hook:publishAllPublicationsToSdkLocalRepository :hook-modern:publishAllPublicationsToSdkLocalRepository :dexkit:publishAllPublicationsToSdkLocalRepository :bom:publishAllPublicationsToSdkLocalRepository; then record common PASSED
else record common FAILED; finish; exit 1; fi
MAVEN="$COMMON/common-build/build/sdk-repository"
if gradle -p "$ROOT" "-PycommonRepository=$MAVEN" :plugin-sdk:publishReleasePublicationToSuiteSdkRepository; then record plugin-sdk PASSED
else record plugin-sdk FAILED; finish; exit 1; fi
SDK="$ROOT/plugin-sdk/build/sdk-repository"
has_apk() { compgen -G "$1/*.apk" >/dev/null; }
if gradle -p "$ROOT" "-PycommonRepository=$MAVEN" :host:clean :host:assembleDebug && has_apk "$ROOT/host/build/outputs/apk/debug"; then record host PASSED
else record host FAILED; fi
while IFS= read -r plugin; do
  if python3 "$ROOT/tools.py" build "$plugin" --clean --common-repo "$MAVEN" --sdk-repo "$SDK" && has_apk "$ROOT/plugins/$plugin/app/build/outputs/apk/debug"; then
    record "$plugin" PASSED
  else
    record "$plugin" FAILED
  fi
done < <(printf '%s' "$PLAN" | python3 -c 'import json,sys;print("\n".join(json.load(sys.stdin)))' | sed '/^$/d')
finish
