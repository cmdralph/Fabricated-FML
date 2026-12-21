#!/bin/bash
# Fetches the reference sources the rules and docs/RESEARCH.md cite into .refs/, each at the commit they name.
# Read only: nothing in them is built, run or shipped.
set -eu
root="$(cd "$(dirname "$0")/.." && pwd)/.refs"
mkdir -p "$root"

fetch() {
	local dir="$root/$1" url="$2" commit="$3"
	if [ "$(git -C "$dir" rev-parse HEAD 2>/dev/null)" = "$commit" ] && [ -d "$dir/.git" ]; then echo "$1 is there"; return; fi
	[ ! -e "$dir" ] || { echo "$dir is there at another commit: move it away first" >&2; return 1; }
	git init -q "$dir"
	git -C "$dir" remote add origin "$url"
	git -C "$dir" fetch -q --depth 1 origin "$commit"
	git -C "$dir" -c advice.detachedHead=false checkout -q FETCH_HEAD
	echo "$1 fetched"
}

fetch fabric-loader https://github.com/FabricMC/fabric-loader cb9523bc29ef775c50b6aef5e43bc56927cd8e67
fetch fabric-api-26.1.2 https://github.com/FabricMC/fabric 1abe2820db1f3304fe06785fee88497bf593aeb2
fetch fabric-api-26.2 https://github.com/FabricMC/fabric 6a8ed6bc5a15a01cd6979998fc950f32a67010dc
fetch fabric-api-26.3 https://github.com/FabricMC/fabric 798eca0911b31e1a79f21b42d83a1b8ad78f30d9
fetch fabric-api-26.4 https://github.com/FabricMC/fabric 16c0f48560582d5ef7a8ffc9924ae393684eb03c
fetch neoforge-26.1 https://github.com/neoforged/NeoForge 86fc2f8aa36389e6d59af8eef2137c5dbe53dbd0
fetch neoforge-26.2 https://github.com/neoforged/NeoForge b6c967adb1ed258f36639204cdea70800d198c0f
fetch neoforge-26.3 https://github.com/neoforged/NeoForge 4dfee609dfebecf1200c29d5ef34674714955fb4
fetch neoforge-26.4 https://github.com/neoforged/NeoForge b3a7868ff02f86b73ef9d6b87635eb43a547d710
fetch bus https://github.com/neoforged/Bus b0584b4cd2528c38b1b3497684a9785589fab27c
fetch forge-1.20.1 https://github.com/MinecraftForge/MinecraftForge ff5a8866aed6d9b9844f6d31eb9763445f9bf1ac
