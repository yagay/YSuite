#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
COMMON="$(cd "${1:?YCommon checkout path required}" && pwd)"
PLUGIN="${2:?Plugin ID required}"
DEST="${3:?Release output directory required}"
# Check release eligibility and clean, pinned Common before invoking SDKs or signing.
python3 - "$ROOT" "$COMMON" "$PLUGIN" <<'PY'
import json, subprocess, sys
from pathlib import Path
root,common=map(Path,sys.argv[1:3]);sys.path.insert(0,str(root));import tools
spec=tools.check(tools.path_for(root/'plugins',sys.argv[3]));tools.need(spec['enabled'] and not spec.get('previewOnly') and not str(spec.get('migrationState','')).startswith('partial'),'Incomplete migration or disabled')
lock=json.loads((root/'common.lock.json').read_text())
assert subprocess.check_output(['git','-C',str(common),'rev-parse','HEAD'],text=True).strip()==lock['commit']
assert not subprocess.check_output(['git','-C',str(common),'status','--porcelain','--untracked-files=no'],text=True).strip()
assert json.loads((common/'common-version.json').read_text())['version']==lock['version']
PY
: "${YSUITE_SIGNING_FILE:?Shared signing configuration required}" "${YSUITE_SIGNING_PASSWORD:?}" "${YSUITE_SIGNING_ALIAS:?}" "${YSUITE_SIGNING_KEY_PASSWORD:?}" "${YSUITE_RELEASE_CERT_SHA256:?}"
gradle -p "$COMMON/common-build" :core:publishAllPublicationsToSdkLocalRepository :ui:publishAllPublicationsToSdkLocalRepository :services:publishAllPublicationsToSdkLocalRepository :hook:publishAllPublicationsToSdkLocalRepository :hook-modern:publishAllPublicationsToSdkLocalRepository :dexkit:publishAllPublicationsToSdkLocalRepository :bom:publishAllPublicationsToSdkLocalRepository
MAVEN="$COMMON/common-build/build/sdk-repository"
gradle -p "$ROOT" "-PycommonRepository=$MAVEN" :plugin-sdk:publishReleasePublicationToSuiteSdkRepository
python3 "$ROOT/tools.py" build "$PLUGIN" --clean --release --common-repo "$MAVEN" --sdk-repo "$ROOT/plugin-sdk/build/sdk-repository"
shopt -s nullglob
apks=("$ROOT/plugins/$PLUGIN/app/build/outputs/apk/release/"*.apk)
[[ ${#apks[@]} == 1 ]] || { echo 'Expected exactly one APK' >&2; exit 1; }
python3 "$ROOT/release_plugin.py" "$PLUGIN" "${apks[0]}" "$DEST"
