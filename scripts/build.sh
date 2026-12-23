#!/bin/bash
# Builds the mod for NeoForge versions: scripts/build.sh <minecraft>... [-- <gradle arguments>]
#
# First it generates what depends on NeoForge's changes to the game (.cache/generated/<minecraft>): the class tweaker,
# the recipes for the members NeoForge adds and for the methods it changes, and the tables the launcher reads. Loom needs
# the class tweaker before it sets up Minecraft, so this can't be a task of the same build. It is redone when a tool, a
# rule or a pinned version changes.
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
	stamp="$(cat "$tools"/lib/*.jar "$client" "$server" "$patched" "$neoforge" "$patches/.complete" "$root/neoforge/by-hand.txt" "$root/neoforge/hooks.rules" "$0" | shasum -a 256)"
	if [ "$(cat "$out/.stamp" 2>/dev/null)" != "$stamp" ]; then
		rm -rf "$out"
		mkdir -p "$out/resources/fabricated-fml"
		main=io.github.cmdralph.fabricatedfml.tools.Main
		java $main tweaks --vanilla "$client,$server" --neoforge "$neoforge" --out "$out/resources/fabricated-fml/runtime.classtweaker"
		java $main members --vanilla "$client,$server" --server "$server" --patched "$patched" --neoforge "$neoforge" --patches "$patches" --by-hand "$root/neoforge/by-hand.txt" --minecraft "$version" --rules "$root/neoforge/hooks.rules" --out "$out/members"
		java $main hooks --vanilla "$client,$server" --server "$server" --patched "$patched" --neoforge "$neoforge" --patches "$patches" --members "$out/members/members.json" --minecraft "$version" --rules "$root/neoforge/hooks.rules" --out "$out/hooks"
		# NeoForge's own jar and the libraries of its installation, which its code calls.
		platform="$(cd "$root/ci" && python3 -B -c 'import sys, seams; print(",".join(seams.jars(sys.argv[1])[2]))' "$version")"
		# The build asks the same of our own mixins.
		printf '%s\n' --vanilla "$client,$server" --patched "$patched" --platform "$platform" > "$out/jars"
		java $main hookseams --vanilla "$client,$server" --patched "$patched" --platform "$platform" --listing "$out/hooks/listing.json" --out "$out/hooks/hooks.json" --needs "$out/resources/fabricated-fml/needs.json"
		java io.github.cmdralph.fabricatedfml.tools.runtime.PlatformTables "$out/tables" "$out/members/members.json" "$patched" "$neoforge" "$out/members/classes,$out/hooks/classes" "$client" "$server"
		java io.github.cmdralph.fabricatedfml.tools.runtime.MovedCalls "$out/resources/fabricated-fml/moved.json" "$out/members/recipes" "$out/hooks/recipes" "$neoforge" "$client" "$server"
		printf '%s\n' "$stamp" > "$out/.stamp"
	fi
	tasks+=(":neoforge:$version:build")
done
selected="$(IFS=,; echo "${versions[*]}")"
exec "$root/scripts/gradle.sh" "-Pffml.mc=$selected" "${tasks[@]}" "$@"
