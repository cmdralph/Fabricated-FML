#!/bin/bash
# Builds the mod for NeoForge and Forge versions: scripts/build.sh <minecraft>... [-- <gradle arguments>]
#
# For a Forge version it first makes the table of names and the games that the generators compare. Nothing of those may be
# shipped or committed. A Forge version that has no project (forge/<minecraft>) stops after generating.
#
# First it generates what depends on the platform's changes to the game (.cache/generated/<minecraft>): the class tweaker,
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

# What a build of a Forge version is made from: the plain games as Fabric Loader renames them, the table of names proved
# against those, the game and Forge's jars with those names, and then what is generated for NeoForge too, from these.
forge_generate() {
	local version="$1" main=io.github.cmdralph.fabricatedfml.tools.Main
	local paths names out stamp client server patched universal patches srg loader others libraries tsrg mojang intermediary obfuscated official
	local games platform pieces jar renamed
	paths="$(python3 -B "$root/ci/inputs.py" "$version")"
	{ read -r client; read -r server; read -r patched; read -r universal; read -r patches; read -r srg; read -r loader
		read -r others; read -r libraries; } <<< "$paths"
	names="$(python3 -B "$root/ci/names_inputs.py" "$version")"
	{ read -r tsrg; read -r mojang; read -r intermediary; read -r obfuscated; read -r official; } <<< "$names"
	out="$root/.cache/generated/$version"
	stamp="$( { printf '%s\n' "$client" "$server" "$patched" "$universal" "$patches/.complete" "$srg" "$tsrg" "$mojang" "$intermediary" "$obfuscated" "$0"
		printf '%s\n' "$loader,$others,$libraries" | tr , '\n'
		printf '%s\n' "$root/forge/by-hand.txt" "$root/forge/hooks.rules" "$tools"/lib/*.jar; } | tr '\n' '\0' | xargs -0 cat | shasum -a 256)"
	[ "$(cat "$out/.stamp" 2>/dev/null)" != "$stamp" ] || return 0
	rm -rf "$out"
	mkdir -p "$out/resources/fabricated-fml"
	games="$out/games"
	java $main games --loader "$loader" --intermediary "$intermediary" --client "$client" --server "$server" --out "$games"
	java $main names --tsrg "$tsrg" --mojang "$mojang" --intermediary "$intermediary" --obf "$obfuscated" --server "$official" --patched "$patched" --renamed "$games/client.jar,$games/server.jar" --out "$out/names.txt"
	java $main games --names "$out/names.txt" --srg "$srg" --patched "$patched" --forge "$universal,$others" --patches "$patches" --libraries "$libraries" --out "$games"
	# Forge's jars for the runtime library, the universal jar first: the renamed one where games wrote one, which is the
	# same for both sides, and otherwise the published one.
	pieces="$(printf '%s\n' "$universal,$others" | tr , '\n' | while IFS= read -r jar; do
		renamed="$games/forge/client/${jar##*/}"
		if [ -f "$renamed" ]; then printf '%s\n' "$renamed"; else printf '%s\n' "$jar"; fi
	done)"
	printf '%s\n' "$pieces" > "$out/pieces"
	universal="${pieces%%$'\n'*}"
	platform="$(printf '%s' "$pieces" | tr '\n' ,)"
	client="$games/client.jar"
	server="$games/server.jar"
	patched="$games/patched.jar"
	java $main tweaks --vanilla "$client,$server" --patched "$patched" --forge "$platform" --names "$out/names.txt" --out "$out/resources/fabricated-fml/runtime.classtweaker"
	java $main members --vanilla "$client,$server" --server "$server" --patched "$patched" --forge "$platform" --names "$out/names.txt" --patches "$patches" --by-hand "$root/forge/by-hand.txt" --minecraft "$version" --rules "$root/forge/hooks.rules" --out "$out/members"
	java $main hooks --vanilla "$client,$server" --server "$server" --patched "$patched" --forge "$platform" --names "$out/names.txt" --patches "$patches" --members "$out/members/members.json" --minecraft "$version" --rules "$root/forge/hooks.rules" --out "$out/hooks"
	# The build asks the same of our own mixins.
	printf '%s\n' --kind forge --names "$out/names.txt" --vanilla "$client,$server" --patched "$patched" --platform "$platform" > "$out/jars"
	java $main hookseams --kind forge --names "$out/names.txt" --vanilla "$client,$server" --patched "$patched" --platform "$platform" --listing "$out/hooks/listing.json" --out "$out/hooks/hooks.json" --needs "$out/resources/fabricated-fml/needs.json"
	java io.github.cmdralph.fabricatedfml.tools.runtime.PlatformTables "$out/tables" "$out/members/members.json" "$patched" "$universal" "$out/members/classes,$out/hooks/classes" "$client" "$server"
	java io.github.cmdralph.fabricatedfml.tools.runtime.MovedCalls "$out/resources/fabricated-fml/moved.json" "$out/members/recipes" "$out/hooks/recipes" "$universal" "$client" "$server"
	java io.github.cmdralph.fabricatedfml.tools.runtime.UncalledMethods "$out/resources/fabricated-fml/uncalled.json" "$root/forge/hooks.rules" "$version" "$out/members/recipes" "$out/hooks/recipes" "$platform,$out/members/classes,$out/hooks/classes" "$patched" "$client" "$server"
	java io.github.cmdralph.fabricatedfml.tools.runtime.UnfilledFields "$root/forge/hooks.rules" "$version" "$root/forge/by-hand.txt" "$out/members/recipes" "$out/hooks/recipes" "$platform,$out/members/classes,$out/hooks/classes" "$patched" "$client" "$server"
	printf '%s\n' "$stamp" > "$out/.stamp"
}

tasks=()
selected=
for version in "${versions[@]}"; do
	platform="$(python3 -B -c 'import json, sys; print(json.load(open(sys.argv[1]))["versions"].get(sys.argv[2], {}).get("platform", ""))' "$root/ci/versions.json" "$version")"
	if [ "$platform" = forge ]; then
		forge_generate "$version"
		[ -d "$root/forge/$version" ] || continue
		tasks+=(":forge:$version:build")
		selected="$selected${selected:+,}$version"
		continue
	fi
	paths="$(python3 -B "$root/ci/inputs.py" "$version")"
	{ read -r client; read -r server; read -r patched; read -r neoforge; read -r patches; } <<< "$paths"
	out="$root/.cache/generated/$version"
	stamp="$(cat "$tools"/lib/*.jar "$client" "$server" "$patched" "$neoforge" "$patches/.complete" "$root/neoforge/by-hand.txt" "$root/neoforge/hooks.rules" "$0" | shasum -a 256)"
	if [ "$(cat "$out/.stamp" 2>/dev/null)" != "$stamp" ]; then
		rm -rf "$out"
		mkdir -p "$out/resources/fabricated-fml"
		main=io.github.cmdralph.fabricatedfml.tools.Main
		java $main tweaks --vanilla "$client,$server" --patched "$patched" --neoforge "$neoforge" --out "$out/resources/fabricated-fml/runtime.classtweaker"
		java $main members --vanilla "$client,$server" --server "$server" --patched "$patched" --neoforge "$neoforge" --patches "$patches" --by-hand "$root/neoforge/by-hand.txt" --minecraft "$version" --rules "$root/neoforge/hooks.rules" --out "$out/members"
		java $main hooks --vanilla "$client,$server" --server "$server" --patched "$patched" --neoforge "$neoforge" --patches "$patches" --members "$out/members/members.json" --minecraft "$version" --rules "$root/neoforge/hooks.rules" --out "$out/hooks"
		# NeoForge's own jar and the libraries of its installation, which its code calls.
		platform="$(cd "$root/ci" && python3 -B -c 'import sys, seams; print(",".join(seams.jars(sys.argv[1])[2]))' "$version")"
		# The build asks the same of our own mixins.
		printf '%s\n' --vanilla "$client,$server" --patched "$patched" --platform "$platform" > "$out/jars"
		java $main hookseams --vanilla "$client,$server" --patched "$patched" --platform "$platform" --listing "$out/hooks/listing.json" --out "$out/hooks/hooks.json" --needs "$out/resources/fabricated-fml/needs.json"
		java io.github.cmdralph.fabricatedfml.tools.runtime.PlatformTables "$out/tables" "$out/members/members.json" "$patched" "$neoforge" "$out/members/classes,$out/hooks/classes" "$client" "$server"
		java io.github.cmdralph.fabricatedfml.tools.runtime.MovedCalls "$out/resources/fabricated-fml/moved.json" "$out/members/recipes" "$out/hooks/recipes" "$neoforge" "$client" "$server"
		java io.github.cmdralph.fabricatedfml.tools.runtime.UncalledMethods "$out/resources/fabricated-fml/uncalled.json" "$root/neoforge/hooks.rules" "$version" "$out/members/recipes" "$out/hooks/recipes" "$platform,$out/members/classes,$out/hooks/classes" "$patched" "$client" "$server"
		java io.github.cmdralph.fabricatedfml.tools.runtime.UnfilledFields "$root/neoforge/hooks.rules" "$version" "$root/neoforge/by-hand.txt" "$out/members/recipes" "$out/hooks/recipes" "$platform,$out/members/classes,$out/hooks/classes" "$patched" "$client" "$server"
		printf '%s\n' "$stamp" > "$out/.stamp"
	fi
	tasks+=(":neoforge:$version:build")
	selected="$selected${selected:+,}$version"
done
[ ${#tasks[@]} -gt 0 ] || exit 0
exec "$root/scripts/gradle.sh" "-Pffml.mc=$selected" "${tasks[@]}" "$@"
