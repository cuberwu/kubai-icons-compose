#!/usr/bin/env bash
# Runs the fidelity parity suite at the scope chosen by tools/ci/changes.mjs.
#
#   PARITY_FULL=true      compare every icon; otherwise only the icons listed in
#                         $CHANGES_DIR/<style>.txt (a style with none is skipped)
#   LAYERED_SHARDED=true  layered runs in its own sharded jobs when PARITY_FULL
set -euo pipefail

cd "$(dirname "$0")/../.."
changes="${CHANGES_DIR:-.tmp/changes}"
cli=tools/parity/src/cli.mjs

run() {
  local style="$1" list="$changes/$2.txt"
  if [[ "${PARITY_FULL:-false}" == true ]]; then
    node "$cli" --style "$style"
  elif [[ -s "$list" ]]; then
    node "$cli" --style "$style" --icons-file "$list"
  else
    echo "[parity] $style: no changed icons, skipped"
  fi
}

run duotone duotone
run duotone-motion duotone
run line line
# Fixed component scenes; they exercise the runtime rather than one icon.
node "$cli" --style component
if [[ "${PARITY_FULL:-false}" == true && "${LAYERED_SHARDED:-false}" == true ]]; then
  echo "[parity] layered: covered by the sharded jobs"
else
  run layered layered
fi
