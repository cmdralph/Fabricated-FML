#!/bin/bash
# Gradle on this Mac's or CI's JDKs: scripts/gradle.sh <gradle arguments>. Minecraft projects go through
# scripts/heavy.sh first; -Pffml.mc=none needs no lock.
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)"
home() {
	local set_by_us="FFML_JAVA_$1" set_by_ci="JAVA_HOME_$1_X64"
	for dir in "${!set_by_us:-}" "${!set_by_ci:-}" "/opt/homebrew/opt/openjdk@$1/libexec/openjdk.jdk/Contents/Home"; do
		if [ -x "$dir/bin/java" ]; then echo "$dir"; return; fi
	done
	echo "No Java $1 found: set FFML_JAVA_$1 to its home" >&2
	return 1
}
j17="$(home 17)"
# Only for the test mods of 1.20.1, whose game NeoForge's toolchain prepares with it.
j21="$(home 21 2>/dev/null || true)"
JAVA_HOME="$(home 25)"
export JAVA_HOME
cd "$root"
exec ./gradlew "-Porg.gradle.java.installations.paths=$j17,${j21:+$j21,}$JAVA_HOME" "$@"
