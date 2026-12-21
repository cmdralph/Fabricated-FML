#!/bin/bash
# Runs one heavy job (a Minecraft-dependent Gradle task or a game launch) at a time in this worktree.
#
#   scripts/heavy.sh [--timeout <seconds>] <command> [<argument>...]
#
# The lock is a folder in the worktree, so each session has its own. A lock whose holder is gone is taken over. On
# a timeout or an interrupt only the job's own process group is stopped. The Mac stays awake while the job runs.
set -u
root="$(cd "$(dirname "$0")/.." && pwd)"
lock="$root/.heavy.lock"
timeout=3600
if [ "${1:-}" = --timeout ]; then timeout="$2"; shift 2; fi
[ $# -gt 0 ] || { echo "usage: scripts/heavy.sh [--timeout <seconds>] <command>..." >&2; exit 2; }
[ -z "${FFML_HEAVY:-}" ] || exec "$@" # already inside a job that holds the lock

started() { ps -o lstart= -p "$1" 2>/dev/null; }
take() { mkdir "$lock" 2>/dev/null && printf '%s\n%s\n%s\n' "$$" "$(started $$)" "$*" > "$lock/holder"; }

waited=0
until take "$@"; do
	pid="$(sed -n 1p "$lock/holder" 2>/dev/null)"
	since="$(sed -n 2p "$lock/holder" 2>/dev/null)"
	# The start time tells the holder from another process that got its number since.
	if [ -n "$pid" ] && [ "$(started "$pid")" != "$since" ]; then
		echo "heavy: taking over the lock of process $pid, which is gone" >&2
		rm -rf "$lock"
		continue
	fi
	if [ -z "$pid" ] && [ "$waited" -ge 10 ]; then rm -rf "$lock"; continue; fi
	[ "$waited" -gt 0 ] || echo "heavy: waiting for: $(sed -n 3p "$lock/holder" 2>/dev/null)" >&2
	[ "$waited" -lt 3600 ] || { echo "heavy: the lock was held for an hour" >&2; exit 75; }
	sleep 5
	waited=$((waited + 5))
done

job=
stop() {
	[ -n "$job" ] || return 0
	kill -TERM -- "-$job" 2>/dev/null || return 0
	for _ in 1 2 3 4 5 6 7 8 9 10; do kill -0 -- "-$job" 2>/dev/null || return 0; sleep 1; done
	kill -KILL -- "-$job" 2>/dev/null
	return 0
}
trap 'rm -rf "$lock"' EXIT
trap 'stop; exit 130' INT TERM HUP

export FFML_HEAVY=1
if command -v caffeinate > /dev/null; then set -- caffeinate -i "$@"; fi
set -m # the job gets a process group of its own
"$@" < /dev/null &
job=$!
set +m
SECONDS=0
while kill -0 "$job" 2>/dev/null; do
	if [ "$SECONDS" -ge "$timeout" ]; then
		echo "heavy: stopped after $timeout seconds" >&2
		stop
		exit 124
	fi
	sleep 1
done
wait "$job"
