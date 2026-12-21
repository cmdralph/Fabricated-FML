#!/bin/bash
# Builds the NeoForge test mods: scripts/testmods.sh build. It depends on Minecraft, so it goes through
# scripts/heavy.sh first.
exec "$(dirname "$0")/gradle.sh" -p testmods "$@"
