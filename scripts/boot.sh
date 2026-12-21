#!/bin/bash
# Boots a server and a client of one version and checks them: scripts/boot.sh <minecraft> [<run>...] [options].
# The options are ci/smoke.py's. It holds the heavy-job lock for the whole run.
root="$(cd "$(dirname "$0")/.." && pwd)"
exec "$root/scripts/heavy.sh" python3 -B "$root/ci/smoke.py" "$@"
