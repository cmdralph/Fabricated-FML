#!/usr/bin/env python3
"""Fetches what a build of the mod for a platform version is generated from, and prints where it is.

ci/inputs.py <minecraft> prints one path a line: Mojang's client jar, the dedicated server's classes, the game as the
platform's installer patches it, the platform's own jar and the folder of its patches.

For a Forge version there is more: Forge's installer patches only the classes it changes, in the names of MCPConfig (SRG),
so the whole game in those names follows, then Fabric Loader's class path, the other Forge jars and the libraries that the
game and Forge run with, each of the last three as one comma-separated line. The table of names is made from what
ci/names_inputs.py prints. Forge's patches come from its sources, which scripts/refs.sh fetches.
"""
import glob
import json
import os
import shutil
import subprocess
import sys
import zipfile

import game
import names_inputs

USERDEV = "https://maven.neoforged.net/releases/net/neoforged/neoforge/{v}/neoforge-{v}-userdev.jar"
# By Forge version, the commit of its sources that the version was built from, and whose patches its classes match.
SOURCES = {"47.4.32": "ff5a8866aed6d9b9844f6d31eb9763445f9bf1ac"}
# By Loader version, the SHA-1 of its jar, which the profile that lists it doesn't give.
LOADERS = {"0.20.1": "7c7f9831e9f27b303d5d08decb5f4258a9f03296"}
# The jars of a Forge installation that run beside the universal jar: those of Forge's own version, and two with theirs.
FORGE_JARS = ("fmlcore", "fmlloader", "javafmllanguage", "lowcodelanguage", "mclanguage")
FORGE_PARTS = ("forgespi", "eventbus")


def patches(version, jar=None):
    """NeoForge's patches as its development kit has them, in a folder of their own."""
    folder = os.path.join(game.CACHE, "platform", "patches-" + version)
    done = os.path.join(folder, ".complete")
    if not os.path.isfile(done):
        jar = jar or game.fetch(USERDEV.format(v=version), os.path.join(game.CACHE, "installers", "neoforge-%s-userdev.jar" % version))
        with zipfile.ZipFile(jar) as kit:
            names = [n for n in kit.namelist() if n.startswith("patches/") and n.endswith(".patch")]
            if not names:
                raise game.GameError("NeoForge's development kit has no patches")
            for name in names:
                target = os.path.normpath(os.path.join(folder, name[len("patches/"):]))
                if not target.startswith(folder + os.sep):
                    raise game.GameError("The development kit has a file outside its folder: " + name)
                os.makedirs(os.path.dirname(target), exist_ok=True)
                with open(target, "wb") as out:
                    out.write(kit.read(name))
        open(done, "w").close()
    return folder


def one(pattern):
    found = glob.glob(pattern)
    if len(found) != 1:
        raise game.GameError("%d files match %s" % (len(found), pattern))
    return found[0]


def refs():
    return os.environ.get("FFML_REFS") or os.path.join(game.ROOT, ".refs")


def forge_patches(version):
    """Forge's patches out of its sources at the version's commit, in a folder like that of NeoForge's."""
    commit = names_inputs.pinned(SOURCES, version, "Forge's sources")
    folder = os.path.join(game.CACHE, "platform", "patches-forge-" + version)
    done = os.path.join(folder, ".complete")
    if os.path.isfile(done):
        with open(done) as f:
            if f.read() == commit:
                return folder
    sources = os.path.join(refs(), "forge-1.20.1")

    def ask(*command):
        try:
            return subprocess.check_output(["git", "-C", sources] + list(command), stderr=subprocess.DEVNULL).decode().strip()
        except (OSError, subprocess.CalledProcessError):
            raise game.GameError("Forge's sources are not in %s: run scripts/refs.sh" % sources)

    if not os.path.isdir(os.path.join(sources, ".git")) or ask("rev-parse", "HEAD") != commit:
        raise game.GameError("Forge's sources in %s are not at commit %s: run scripts/refs.sh" % (sources, commit))
    if ask("status", "--porcelain", "--", "patches/minecraft"):
        raise game.GameError("Forge's patches in %s are changed" % sources)
    shutil.rmtree(folder, ignore_errors=True)
    shutil.copytree(os.path.join(sources, "patches", "minecraft"), folder)
    with open(done, "w") as f:
        f.write(commit)
    return folder


def loader_class_path(minecraft):
    """Fabric Loader's jar and the ASM its profile runs it on: what renames the game when players run it."""
    version = game.VERSIONS["loader"]
    checksum = names_inputs.pinned(LOADERS, version, "Fabric Loader")
    entries, downloads = game.libraries(game.fabric_profile(minecraft, version, "profile"), os.path.join(game.CACHE, "libraries"))
    wanted = [(name, path) for name, path in entries if name.startswith(("net.fabricmc:fabric-loader:", "org.ow2.asm:"))]
    paths = {path for _, path in wanted}
    for url, path, sha in downloads:
        if path in paths:
            game.fetch(url, path, checksum if os.path.basename(path).startswith("fabric-loader-") else sha)
    if not any(name.startswith("net.fabricmc:fabric-loader:") for name, _ in wanted):
        raise game.GameError("Fabric's profile for %s names no Loader" % minecraft)
    return [path for _, path in wanted]


def patched_client(folder, installer, version):
    """The classes Forge changes, as its installer made them; the installer's profile has their hash."""
    path = one(os.path.join(folder, "libraries", "net", "minecraftforge", "forge", "*-" + version, "forge-*-client.jar"))
    try:
        with zipfile.ZipFile(installer) as archive:
            expected = json.loads(archive.read("install_profile.json").decode("utf-8"))["data"]["PATCHED_SHA"]["client"]
    except (KeyError, TypeError, ValueError, zipfile.BadZipFile) as error:
        raise game.GameError("Forge's installer doesn't say what it patches the client to: %r" % error)
    if game.sha1(path) != expected.strip("'"):
        raise game.GameError("%s is not what Forge's installer makes: delete %s" % (path, folder))
    return path


def forge_libraries(folder, minecraft):
    """Mojang's libraries of the game and those of Forge's profile."""
    entries, downloads = game.libraries(game.vanilla(minecraft), os.path.join(game.CACHE, "libraries"))
    game.fetch_all(downloads)
    profile = one(os.path.join(folder, "versions", "*-forge-*", "*-forge-*.json"))
    with open(profile) as f:
        listed = json.load(f)["libraries"]
    ours = [os.path.join(folder, "libraries", library["downloads"]["artifact"]["path"]) for library in listed]
    missing = [path for path in ours if not os.path.isfile(path)]
    if missing:
        raise game.GameError("Forge's installation lacks " + missing[0])
    return [path for _, path in entries] + ours


def forge(minecraft, version):
    """The lines for a Forge version, in the order above."""
    installer = names_inputs.installer(version)
    folder = game.platform_install(minecraft, "client")
    libraries = os.path.join(folder, "libraries", "net", "minecraftforge")
    ours = [one(os.path.join(libraries, name, "*-" + version, "*.jar")) for name in FORGE_JARS]
    ours += [one(os.path.join(libraries, name, "*", "*.jar")) for name in FORGE_PARTS]
    return [game.game_jar(minecraft, "client"),
            game.unbundled_server(minecraft),
            patched_client(folder, installer, version),
            one(os.path.join(libraries, "forge", "*-" + version, "forge-*-universal.jar")),
            forge_patches(version),
            one(os.path.join(folder, "libraries", "net", "minecraft", "client", "*", "client-*-srg.jar")),
            ",".join(loader_class_path(minecraft)),
            ",".join(ours),
            ",".join(forge_libraries(folder, minecraft))]


def main():
    minecraft = sys.argv[1]
    pins = game.VERSIONS["versions"].get(minecraft)
    if not pins:
        raise game.GameError("%s is not a version that is built" % minecraft)
    if pins["platform"] == "forge":
        print("\n".join(forge(minecraft, pins["platform_version"])))
        return
    version = pins["platform_version"]
    libraries = os.path.join(game.platform_install(minecraft, "client"), "libraries", "net", "neoforged")
    print(game.game_jar(minecraft, "client"))
    print(game.unbundled_server(minecraft))
    print(one(os.path.join(libraries, "minecraft-client-patched", version, "*.jar")))
    print(one(os.path.join(libraries, "neoforge", version, "*-universal.jar")))
    print(patches(version))


if __name__ == "__main__":
    try:
        main()
    except game.GameError as error:
        sys.exit(str(error))
