#!/usr/bin/env python3
"""Fetches what the table of names of a Forge version is made from, and prints where it is.

ci/names_inputs.py <minecraft> prints one path a line: MCPConfig's joined.tsrg, Mojang's client mappings, Intermediary's
jar, Mojang's client jar and the classes of its server, which the tools' `names` program takes as --tsrg, --mojang,
--intermediary, --obf and --server.

Forge's installer is read for where MCPConfig is and what its hash is, and is not run. Mojang's files are checked against
the hashes of its version manifest, and the two others against the hashes here.
"""
import json
import os
import sys
import zipfile

import game

# SHA-1 of the files whose hashes no list that is checked itself gives: Forge's installer by Forge version,
# Intermediary's jar by Minecraft version.
INSTALLERS = {"47.4.32": "f0cc7ca229a7df939e17357ebf8078401879bd29"}
INTERMEDIARY = {"1.20.1": "97d0bff94981e37bd7a4362deee53c9a84e3fb21"}
FORGE_MAVEN = "https://maven.minecraftforge.net/"
MCP_CONFIG = "de.oceanlabs.mcp:mcp_config:"


def pinned(hashes, version, what):
    if version not in hashes:
        raise game.GameError("No hash of %s %s is pinned here" % (what, version))
    return hashes[version]


def installer(forge):
    return game.fetch(game.MAVENS["forge"].format(v=forge), os.path.join(game.CACHE, "installers", "forge-%s.jar" % forge),
                      pinned(INSTALLERS, forge, "Forge's installer"))


def mcp_config(jar):
    """MCPConfig's zip as the installer's profile lists it."""
    try:
        with zipfile.ZipFile(jar) as archive:
            profile = json.loads(archive.read("install_profile.json").decode("utf-8"))
        found = [library["downloads"]["artifact"] for library in profile["libraries"]
                 if library["name"].startswith(MCP_CONFIG) and library["name"].endswith("@zip")]
        artifact = found[0] if len(found) == 1 else None
        url, path, checksum = artifact["url"], artifact["path"], artifact["sha1"]
    except (KeyError, TypeError, ValueError, zipfile.BadZipFile) as error:
        raise game.GameError("Forge's installer doesn't say where one MCPConfig is: %r" % error)
    root = os.path.normpath(os.path.join(game.CACHE, "libraries"))
    target = os.path.normpath(os.path.join(root, path))
    if not url.startswith(FORGE_MAVEN) or not target.startswith(root + os.sep):
        raise game.GameError("Forge's installer has MCPConfig in an unexpected place: %s, %s" % (url, path))
    return game.fetch(url, target, checksum)


def srg_names(config):
    """joined.tsrg out of MCPConfig's zip, beside it."""
    target = os.path.join(os.path.dirname(config), "joined.tsrg")
    with zipfile.ZipFile(config) as archive:
        try:
            data = archive.read("config/joined.tsrg")
        except KeyError:
            raise game.GameError("MCPConfig has no config/joined.tsrg: " + config)
    with open(target + ".part", "wb") as out:
        out.write(data)
    os.replace(target + ".part", target)
    return target


def client_mappings(minecraft):
    download = game.vanilla(minecraft)["downloads"]["client_mappings"]
    return game.fetch(download["url"], os.path.join(game.CACHE, "versions", minecraft, "client-mappings.txt"), download["sha1"])


def intermediary(minecraft):
    path = game.maven_path("net.fabricmc:intermediary:" + minecraft)
    return game.fetch(game.FABRIC_MAVEN + path, os.path.join(game.CACHE, "libraries", path),
                      pinned(INTERMEDIARY, minecraft, "Intermediary"))


def inputs(minecraft):
    """The five paths, in the order above."""
    pins = game.VERSIONS["versions"].get(minecraft)
    if not pins or pins["platform"] != "forge":
        raise game.GameError("%s is not a Forge version" % minecraft)
    return [srg_names(mcp_config(installer(pins["platform_version"]))), client_mappings(minecraft), intermediary(minecraft),
            game.game_jar(minecraft, "client"), game.unbundled_server(minecraft)]


def main():
    print("\n".join(inputs(sys.argv[1])))


if __name__ == "__main__":
    try:
        main()
    except game.GameError as error:
        sys.exit(str(error))
