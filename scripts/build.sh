#!/bin/bash
# Builds the mod for NeoForge versions: scripts/build.sh <minecraft>... [-- <gradle arguments>]
#
# First it generates what depends on NeoForge's changes to the game (.cache/generated/<minecraft>): the class tweaker,
# the recipes for the members NeoForge adds, and the tables the launcher reads. Loom needs the class tweaker before it
# sets up Minecraft, so this can't be a task of the same build. It is redone when a tool or a pinned version changes.
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)"
[ -n "${FFML_HEAVY:-}" ] || exec "$root/scripts/heavy.sh" "$root/scripts/build.sh" "$@"
versions=()
while [ $# -gt 0 ] && [ "$1" != -- ]; do versions+=("$1"); shift; done
[ $# -eq 0 ] || shift
[ ${#versions[@]} -gt 0 ] || { echo "usage: scripts/build.sh <minecraft>... [-- <gradle arguments>]" >&2; exit 2; }

"$root/scripts/gradle.sh" -Pffml.mc=none -q :tools:installDist
tools="$root/tools/build/install/tools"
JAVA_HOME="${FFML_JAVA_25:-${JAVA_HOME_25_X64:-/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home}}"
java() { "$JAVA_HOME/bin/java" -Xmx3G -cp "$tools/lib/*" "$@"; }

tasks=()
for version in "${versions[@]}"; do
	paths="$(python3 -B "$root/ci/inputs.py" "$version")"
	{ read -r client; read -r server; read -r patched; read -r neoforge; read -r patches; } <<< "$paths"
	out="$root/.cache/generated/$version"
	stamp="$(cat "$tools"/lib/*.jar "$client" "$server" "$patched" "$neoforge" "$patches/.complete" "$root/neoforge/by-hand.txt" "$0" | shasum -a 256)"
	if [ "$(cat "$out/.stamp" 2>/dev/null)" != "$stamp" ]; then
		rm -rf "$out"
		mkdir -p "$out/resources/fabricated-fml"
		main=io.github.cmdralph.fabricatedfml.tools.Main
		java $main tweaks --vanilla "$client,$server" --neoforge "$neoforge" --out "$out/resources/fabricated-fml/runtime.classtweaker"
		java $main members --vanilla "$client,$server" --server "$server" --patched "$patched" --neoforge "$neoforge" --patches "$patches" --by-hand "$root/neoforge/by-hand.txt" --out "$out/members"
		java io.github.cmdralph.fabricatedfml.tools.runtime.PlatformTables "$out/tables" "$out/members/members.json" "$patched" "$neoforge" "$out/members/classes" "$client" "$server"
		printf '%s\n' "$stamp" > "$out/.stamp"
	fi
	tasks+=(":neoforge:$version:build")
done
selected="$(IFS=,; echo "${versions[*]}")"
exec "$root/scripts/gradle.sh" "-Pffml.mc=$selected" "${tasks[@]}" "$@"
