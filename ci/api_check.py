#!/usr/bin/env python3
"""Link-checks the platform APIs against the unpatched game: ci/api_check.py <minecraft>... (scripts/api-check.sh builds the tool)

Writes build/api-check/<minecraft>.json and .md: what NeoForge's or Forge's own API jar needs of a game that isn't
patched. Where the mod is built for the version, <minecraft>-ours.* says what its runtime library still lacks after all
that the mod adds.
"""
import json
import os
import subprocess
import sys
import tempfile
import zipfile

import game

OUT = os.path.join(game.ROOT, "build", "api-check")
TOOL = "io.github.cmdralph.fabricatedfml.tools.api.ApiCheck"
MCP = "1.20.1-20230612.114412"


def installed(minecraft):
    """The platform's libraries folder and the class path of its version file, as (name, path)."""
    pins = game.VERSIONS["versions"][minecraft]
    folder = game.platform_install(minecraft, "client")
    versions = os.path.join(folder, "versions")
    names = [name for name in os.listdir(versions) if pins["platform_version"] in name]
    if len(names) != 1:
        raise game.GameError("%s has %d version files" % (versions, len(names)))
    with open(os.path.join(versions, names[0], names[0] + ".json")) as f:
        entries = game.libraries(json.load(f), os.path.join(folder, "libraries"))[0]
    return os.path.join(folder, "libraries"), [entry for entry in entries if os.path.isfile(entry[1])]


def vanilla(minecraft):
    entries = game.libraries(game.vanilla(minecraft), os.path.join(game.CACHE, "libraries"))[0]
    return [path for name, path in entries if os.path.isfile(path) and "natives" not in os.path.basename(path)]


def api(minecraft):
    pins = game.VERSIONS["versions"][minecraft]
    folder, entries = installed(minecraft)
    if pins["platform"] == "neoforge":
        platform = [path for name, path in entries if name.startswith("net.neoforged")]
        jar = one(folder, "net/neoforged/neoforge/%s" % pins["platform_version"], "-universal.jar")
        return "neoforge", platform, [path for _, path in entries] + vanilla(minecraft) + [folder], ["--api", jar]
    version = "%s-%s" % (minecraft, pins["platform_version"])
    # Forge finds these itself, so its version file doesn't list them.
    found = [one(folder, "net/minecraftforge/%s/%s" % (name, version), "%s-%s.jar" % (name, version))
             for name in ("fmlcore", "javafmllanguage", "lowcodelanguage", "mclanguage")]
    platform = [path for name, path in entries if name.startswith(("net.minecraftforge", "cpw.mods"))] + found
    names = os.path.join(folder, "de", "oceanlabs", "mcp", "mcp_config", MCP, "mcp_config-%s-mappings.txt" % MCP)
    client = os.path.join(folder, "net", "minecraft", "client", MCP, "client-%s-mappings.txt" % MCP)
    intermediary = os.path.join(game.CACHE, "libraries", "net", "fabricmc", "intermediary", minecraft, "intermediary-%s.jar" % minecraft)
    return "forge", platform, [path for _, path in entries] + found + vanilla(minecraft) + [folder], [
        "--api", one(folder, "net/minecraftforge/forge/" + version, "-universal.jar"), "--obf-to-srg", names,
        "--class-names", client, "--intermediary", intermediary]


def one(folder, path, suffix):
    directory = os.path.join(folder, *path.split("/"))
    found = [name for name in os.listdir(directory) if name.endswith(suffix)]
    if len(found) != 1:
        raise game.GameError("%d files in %s end in %s" % (len(found), directory, suffix))
    return os.path.join(directory, found[0])


def nested(jars, scratch):
    """The jars and those inside them, which Fabric Loader unpacks."""
    everything = []
    for jar in jars:
        everything.append(jar)
        with zipfile.ZipFile(jar) as outer:
            for number, name in enumerate(n for n in outer.namelist() if n.startswith("META-INF/jars/") and n.endswith(".jar")):
                target = os.path.join(scratch, "%d-%d-%s" % (len(everything), number, os.path.basename(name)))
                with open(target, "wb") as out:
                    out.write(outer.read(name))
                everything.append(target)
    return everything


def ours(minecraft, scratch):
    """The same for the runtime library in our jar, with all that it adds to the game; None when it isn't built."""
    runtime = os.path.join(game.ROOT, "neoforge", minecraft, "build", "runtime", "runtime.jar")
    shapes = os.path.join(game.CACHE, "generated", minecraft, "tables", "data", "shapes.json")
    if not os.path.isfile(runtime) or not os.path.isfile(shapes):
        return None
    with zipfile.ZipFile(runtime) as jar:
        for name in ("runtime.classtweaker", "additions.json"):
            with open(os.path.join(scratch, name), "wb") as out:
                out.write(jar.read("fabricated-fml/" + name))
    _, entries = installed(minecraft)
    profile = game.fabric_profile(minecraft, game.VERSIONS["loader"], "profile")
    fabric = [path for _, path in game.libraries(profile, os.path.join(game.CACHE, "libraries"))[0] if os.path.isfile(path)]
    modules = [os.path.join(game.ROOT, module, "build", "libs", name) for module in ("core", "loader-bridge")
               for name in sorted(os.listdir(os.path.join(game.ROOT, module, "build", "libs"))) if name.endswith(".jar")]
    platform = modules + nested(fabric + [game.fabric_api(minecraft)], scratch)
    libraries = [path for name, path in entries if not name.startswith("net.neoforged")] + vanilla(minecraft)
    return "neoforge", platform, libraries, ["--api", runtime, "--tweaks", os.path.join(scratch, "runtime.classtweaker"),
                                             "--additions", os.path.join(scratch, "additions.json"), "--shapes", shapes,
                                             "--carriers", "io/github/cmdralph/fabricatedfml/neoforge/constructors"]


def check(minecraft, name, parts):
    kind, platform, libraries, more = parts
    jars = ",".join([game.game_jar(minecraft, "client"), game.unbundled_server(minecraft)])
    out = os.path.join(OUT, name)
    subprocess.run([game.java(25), "-Xmx3G", "-cp", os.path.join(game.ROOT, "tools", "build", "install", "tools", "lib", "*"), TOOL, kind,
                    "--game", jars, "--platform", ",".join(platform), "--libraries", ",".join(dict.fromkeys(libraries)), *more,
                    "--out", out + ".json", "--markdown", out + ".md"], check=True, stdout=subprocess.DEVNULL)
    with open(out + ".json") as f:
        result = json.load(f)
    causes = result["totals"]["byCause"]
    print("%-12s %5d classes, %4d unresolved references: %s; %d distinct members missing" % (
        name, result["classesChecked"], result["totals"]["references"],
        ", ".join("%s %d" % item for item in causes.items() if item[1]), result["totals"]["missingMembers"]), flush=True)


def main():
    os.makedirs(OUT, exist_ok=True)
    for minecraft in sys.argv[1:] or list(game.VERSIONS["versions"]):
        check(minecraft, minecraft, api(minecraft))
        if game.VERSIONS["versions"][minecraft]["platform"] == "neoforge":
            with tempfile.TemporaryDirectory() as scratch:
                parts = ours(minecraft, scratch)
                if parts:
                    check(minecraft, minecraft + "-ours", parts)


if __name__ == "__main__":
    try:
        main()
    except (game.GameError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
