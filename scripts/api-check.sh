#!/bin/bash
# Link-checks NeoForge's and Forge's API jars against the unpatched game: scripts/api-check.sh [<minecraft>...], all
# versions when none is named. The results are in build/api-check/; ci/api_check.py says what they are.
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)"
[ -n "${FFML_HEAVY:-}" ] || exec "$root/scripts/heavy.sh" "$root/scripts/api-check.sh" "$@"
"$root/scripts/gradle.sh" -Pffml.mc=none -q :tools:installDist
exec python3 -B "$root/ci/api_check.py" "$@"
