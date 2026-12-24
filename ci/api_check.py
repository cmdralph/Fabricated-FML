#!/usr/bin/env python3
"""Link-checks the platform APIs against the unpatched game: ci/api_check.py <minecraft>... (scripts/api-check.sh builds the tool)

Writes build/api-check/<minecraft>.json and .md: what NeoForge's or Forge's own API jar needs of a game that isn't
patched. Where the mod is built for the version, <minecraft>-ours.* says what its runtime library still lacks after all
that the mod adds.

A Forge version is checked with the game and Forge's jars as the build wrote them, under the names that Fabric Loader runs
the game with (scripts/build.sh <minecraft> first). There, a reference of our own classes that doesn't resolve is a fault.
"""
import json
import os
import subprocess
import sys
import tempfile
import zipfile

import game
import inputs

OUT = os.path.join(game.ROOT, "build", "api-check")
TOOL = "io.github.cmdralph.fabricatedfml.tools.api.ApiCheck"
# What the names of our own classes start with.
OURS = "io/github/cmdralph/fabricatedfml/"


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


def generated(minecraft):
    """Where the build writes what it generates for a version."""
    return os.path.join(game.CACHE, "generated", minecraft)


def built(minecraft, *parts):
    """A file that the build of a Forge version wrote."""
    path = os.path.join(generated(minecraft), *parts)
    if not os.path.isfile(path):
        raise game.GameError("%s is not there: run scripts/build.sh %s" % (path, minecraft))
    return path


def forge_jars(minecraft):
    """Forge's own jars of the installation, the universal one first: each as the build renamed it, or else as installed."""
    version = "%s-%s" % (minecraft, game.VERSIONS["versions"][minecraft]["platform_version"])
    libraries = os.path.join(installed(minecraft)[0], "net", "minecraftforge")
    published = [inputs.one(os.path.join(libraries, "forge", version, "forge-*-universal.jar"))]
    published += [inputs.one(os.path.join(libraries, name, version, "*.jar")) for name in inputs.FORGE_JARS]
    published += [inputs.one(os.path.join(libraries, name, "*", "*.jar")) for name in inputs.FORGE_PARTS]
    renamed = os.path.join(generated(minecraft), "games", "forge", "client")
    return [os.path.join(renamed, os.path.basename(path)) if os.path.isfile(os.path.join(renamed, os.path.basename(path)))
            else path for path in published]


def api(minecraft):
    """The kind, the game's jars, the platform's, the libraries and what else the tool gets for a platform's own API."""
    pins = game.VERSIONS["versions"][minecraft]
    folder, entries = installed(minecraft)
    if pins["platform"] == "neoforge":
        platform = [path for name, path in entries if name.startswith("net.neoforged")]
        jar = one(folder, "net/neoforged/neoforge/%s" % pins["platform_version"], "-universal.jar")
        return ("neoforge", game_jars(minecraft), platform, [path for _, path in entries] + vanilla(minecraft) + [folder],
                ["--api", jar])
    jars = forge_jars(minecraft)
    platform = jars[1:] + [path for name, path in entries if name.startswith("cpw.mods")]
    libraries = [path for name, path in entries if not name.startswith("net.minecraftforge")] + vanilla(minecraft) + [folder]
    return "forge-renamed", renamed_games(minecraft), platform, libraries, ["--api", jars[0]]


def game_jars(minecraft):
    """The game as Mojang publishes it."""
    return [game.game_jar(minecraft, "client"), game.unbundled_server(minecraft)]


def renamed_games(minecraft):
    """The game as Fabric Loader renames it."""
    return [built(minecraft, "games", "client.jar"), built(minecraft, "games", "server.jar")]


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
    forge = game.VERSIONS["versions"][minecraft]["platform"] == "forge"
    # Forge's one version needs no folder of its own.
    module = ("forge",) if forge else ("neoforge", minecraft)
    runtime = os.path.join(game.ROOT, *module, "build", "runtime", "runtime.jar")
    shapes = os.path.join(generated(minecraft), "tables", "data", "shapes.json")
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
    # The platform's own libraries are in the runtime library.
    libraries = [path for name, path in entries
                 if not name.startswith("net.minecraftforge" if forge else "net.neoforged")] + vanilla(minecraft)
    more = ["--api", runtime, "--tweaks", os.path.join(scratch, "runtime.classtweaker"),
            "--additions", os.path.join(scratch, "additions.json"), "--shapes", shapes]
    if forge:
        return "forge-renamed", renamed_games(minecraft), platform, libraries, more + ["--own", OURS]
    return "neoforge", game_jars(minecraft), platform, libraries, more


def check(minecraft, name, parts):
    kind, games, platform, libraries, more = parts
    jars = ",".join(games)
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
    own = result.get("own")
    if own:
        raise game.GameError("%s: %d references of our own classes don't resolve, such as %s (see %s.md)" % (
            name, len(own), own[0], out))


def main():
    os.makedirs(OUT, exist_ok=True)
    for minecraft in sys.argv[1:] or list(game.VERSIONS["versions"]):
        check(minecraft, minecraft, api(minecraft))
        with tempfile.TemporaryDirectory() as scratch:
            parts = ours(minecraft, scratch)
            if parts:
                check(minecraft, minecraft + "-ours", parts)


if __name__ == "__main__":
    try:
        main()
    except (game.GameError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
