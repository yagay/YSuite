#!/usr/bin/env bash
# Retry only transient upstream repository HTTP errors; do not retry source/test failures.
set -euo pipefail
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  if "$@" 2>&1 | tee "$log"; then
    exit 0
  fi
  if [[ "$attempt" == 3 ]] || ! grep -Eqi 'status code (429|502|503|504)\b|HTTP (429|502|503|504)\b' "$log"; then
    exit 1
  fi
  delay=$((attempt * 17 + RANDOM % 8))
  printf 'Transient dependency response; retrying in %s seconds.\n' "$delay" >&2
  sleep "$delay"
done
