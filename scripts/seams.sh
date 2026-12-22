#!/bin/bash
# Ranks the places where NeoForge's patched game calls into NeoForge: scripts/seams.sh [<minecraft>...] [--mod-list <file>]
# [--runtimes <checkout>], all NeoForge versions when none is named. ci/seams.py says what it reads and writes.
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)"
[ -n "${FFML_HEAVY:-}" ] || exec "$root/scripts/heavy.sh" "$root/scripts/seams.sh" "$@"
"$root/scripts/gradle.sh" -Pffml.mc=none -q :tools:installDist
exec python3 -B "$root/ci/seams.py" "$@"
