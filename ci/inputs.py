#!/usr/bin/env python3
"""Fetches what a build of the mod for a NeoForge version is generated from, and prints where it is.

ci/inputs.py <minecraft> prints one path a line: Mojang's client jar, the dedicated server's classes, the game as
NeoForge's installer patches it, NeoForge's own jar and the folder of its patches.
"""
import glob
import os
import sys
import zipfile

import game

USERDEV = "https://maven.neoforged.net/releases/net/neoforged/neoforge/{v}/neoforge-{v}-userdev.jar"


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


def main():
    minecraft = sys.argv[1]
    pins = game.VERSIONS["versions"][minecraft]
    if pins["platform"] != "neoforge":
        raise game.GameError("%s is not a NeoForge version" % minecraft)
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
