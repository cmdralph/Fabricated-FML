#!/usr/bin/env python3
"""Ranks the seams of the platforms' patches: ci/seams.py [<minecraft>...] (scripts/seams.sh builds the tool)

Writes build/seams/<minecraft>.json and .md: every place where NeoForge's or Forge's patched game calls into it, sorted into
seams and ranked by how many corpus mods reach them. A run of all NeoForge versions, which is the run without a version
named, with their corpus lists and built runtime libraries also writes docs/SEAMS.md, one table of them all; any other run
of them writes it to build/seams/SEAMS.md. A Forge version has a page of its own, docs/SEAMS-<minecraft>.md, under the same
conditions, and needs what scripts/build.sh <minecraft> generates.

--mod-list <file>    jars to rank by, one path a line, in place of the corpus lists of ci/corpus.py
--runtimes <folder>  the checkout whose built runtime libraries and generated files say which hooks are done and which are
                     generated; this one by default
"""
import argparse
import json
import os
import subprocess
import sys

import api_check
import corpus
import game
import inputs

OUT = os.path.join(game.ROOT, "build", "seams")
PAGE = os.path.join(game.ROOT, "docs", "SEAMS.md")
DEVELOPED = "26.3"


def versions_of(platform):
    return [name for name, pins in game.VERSIONS["versions"].items() if pins["platform"] == platform]


def neoforge_versions():
    return versions_of("neoforge")


def is_forge(minecraft):
    return game.VERSIONS["versions"][minecraft]["platform"] == "forge"


def jars(minecraft):
    """The game's jars, the patched one and the platform's own; Forge's under the names that the game runs with."""
    if is_forge(minecraft):
        patched = api_check.built(minecraft, "games", "patched.jar")
        return api_check.renamed_games(minecraft), patched, api_check.forge_jars(minecraft)
    folder, entries = api_check.installed(minecraft)
    version = game.VERSIONS["versions"][minecraft]["platform_version"]
    patched = inputs.one(os.path.join(folder, "net", "neoforged", "minecraft-client-patched", version, "*.jar"))
    universal = api_check.one(folder, "net/neoforged/neoforge/%s" % version, "-universal.jar")
    libraries = [path for name, path in entries
                 if name.startswith("net.neoforged") and "minecraft-client-patched" not in path]
    vanilla = [game.game_jar(minecraft, "client"), game.unbundled_server(minecraft)]
    return vanilla, patched, list(dict.fromkeys([universal] + libraries))


def runtime_library(runtimes, minecraft):
    return os.path.join(runtimes, game.VERSIONS["versions"][minecraft]["platform"], minecraft, "build", "runtime", "runtime.jar")


def hook_listing(runtimes, minecraft):
    return os.path.join(runtimes, ".cache", "generated", minecraft, "hooks", "listing.json")


def shortfalls(versions, mod_list, runtimes, every=None):
    """Why a run can't say all that its page says; nothing when it can. A page is of every version of NeoForge by default."""
    reasons = []
    if versions != (every or neoforge_versions()):
        reasons.append("not every version was ranked")
    if mod_list:
        reasons.append("the mods weren't the corpus")
    # Without either, hooks of that version would read as open that aren't.
    for what, path in (("no runtime library is built", runtime_library), ("no hooks are generated", hook_listing)):
        missing = [name for name in versions if not os.path.isfile(path(runtimes, name))]
        if missing:
            reasons.append("%s for %s" % (what, ", ".join(missing)))
    return reasons


def lines(text):
    return [line.strip() for line in text.splitlines() if line.strip()]


def ranked_jars(minecraft, mod_list):
    """The jars to rank by, and those they depend on."""
    if mod_list:
        with open(mod_list) as f:
            return lines(f.read()), []
    directory = os.path.join(game.ROOT, "ci", "corpus")
    items = corpus.pins(minecraft, directory)
    with open(os.path.join(directory, minecraft + ".json")) as f:
        ranked = len(json.load(f)["mods"])
    paths = []
    for item in items:
        path = corpus.mod_path(item, game.CACHE)
        # A cut-off or replaced file would be ranked as if it were the mod.
        if not os.path.isfile(path) or not corpus.matches(path, item):
            raise game.GameError("%s is missing or is not the pinned file: run ci/corpus.py fetch %s" % (path, minecraft))
        paths.append(path)
    return paths[:ranked], paths[ranked:]


def joined(paths):
    for path in paths:
        if "," in path:
            raise game.GameError("The tool's lists are split at commas, so it can't read " + path)
        if not os.path.isfile(path):
            raise game.GameError("No such jar: " + path)
    return ",".join(paths)


def run(minecraft, mod_list, runtimes):
    vanilla, patched, platform = jars(minecraft)
    mods, dependencies = ranked_jars(minecraft, mod_list)
    out = os.path.join(OUT, minecraft)
    command = [game.java(25), "-Xmx3G", "-cp", os.path.join(game.ROOT, "tools", "build", "install", "tools", "lib", "*"),
               "io.github.cmdralph.fabricatedfml.tools.Main", "seams", "--vanilla", joined(vanilla), "--patched", patched,
               "--platform", joined(platform), "--out", out + ".json", "--markdown", out + ".md",
               "--config", os.path.join(game.ROOT, "forge" if is_forge(minecraft) else "neoforge", "src", "main", "resources",
                                        "fabricated-fml", "platform.json")]
    if is_forge(minecraft):
        command += ["--kind", "forge", "--names", api_check.built(minecraft, "names.txt")]
    runtime = runtime_library(runtimes, minecraft)
    if os.path.isfile(runtime):
        command += ["--ours", runtime]
    else:
        print("%s: no runtime library at %s, so every hook of a mixin counts as open" % (minecraft, runtime), file=sys.stderr)
    listing = hook_listing(runtimes, minecraft)
    if os.path.isfile(listing):
        command += ["--listing", listing]
    else:
        print("%s: no listing at %s, so every generated hook counts as open" % (minecraft, listing), file=sys.stderr)
    if mods:
        command += ["--mods", joined(mods)]
    if dependencies:
        command += ["--dependencies", joined(dependencies)]
    subprocess.run(command, check=True, stdout=subprocess.DEVNULL)
    with open(out + ".json") as f:
        result = json.load(f)
    totals = result["totals"]
    print("%-7s %4d seams, %4d reached by %d mods; %4d hook points in %d methods: %d done, %d generated, %d open" % (
        minecraft, totals["seams"], totals["seamsReached"], totals["mods"], totals["hookPoints"], totals["methodsWithHooks"],
        totals["hookPoints-done"], totals["hookPoints-generated"], totals["hookPoints-open"]), flush=True)
    for one in result["skipped"]["jars"]:
        print("%s: could not read %s: %s" % (minecraft, one["jar"], one["reason"]), file=sys.stderr)
    return result


def merge(results, developed=DEVELOPED):
    """One row a seam over all versions, the most reached first: {version: result} to a list of rows."""
    rows = {}
    for minecraft, result in results.items():
        for seam in result["seams"]:
            rows.setdefault(seam["id"], {})[minecraft] = seam

    def row(name, seams):
        shown = seams.get(developed) or seams[max(seams)]
        statuses = {seam["status"] for seam in seams.values()}
        return {"id": name, "mods": {minecraft: seam["mods"] for minecraft, seam in seams.items()},
                "points": len(shown["points"]), "side": "client" if all(s["side"] == "client" for s in seams.values()) else "both",
                "status": statuses.pop() if len(statuses) == 1 else "part"}

    merged = [row(name, seams) for name, seams in rows.items()]
    merged.sort(key=lambda r: (-sum(r["mods"].values()), -r["mods"].get(developed, 0), -r["points"], r["id"]))
    return merged


def page(results, product="NeoForge", developed=DEVELOPED):
    """The page of one platform's versions; {version: result}."""
    versions = list(results)
    merged = merge(results, developed)
    reached = [row for row in merged if any(row["mods"].values())]
    unreached = sorted("`%s`" % row["id"] for row in merged if not any(row["mods"].values()))
    out = ["# Seams", "",
           "Generated by `scripts/seams.sh%s`; don't edit. Each seam is a family of places where %s's patched Minecraft "
           "calls into %s. They are ranked by how many corpus mods reach them, summed over the versions (ties: %s), "
           "and are implemented in that order. A version's column is the number of its mods that reach the seam, `-` where "
           "it has no such seam. Hook points are those of %s where it has the seam, a seam is `client` when it is in every "
           "version that has it, and its status is `part` where the versions differ." % (
               "" if product == "NeoForge" else " " + developed, product, product, developed, developed), "",
           "| Version | Seams | Reached | Hook points | Done | Generated | Open | Mods | Unsupported mods |",
           "|---|--:|--:|--:|--:|--:|--:|--:|--:|"]
    for minecraft in versions:
        t = results[minecraft]["totals"]
        out.append("| %s | %d | %d | %d | %d | %d | %d | %d | %d |" % (
            minecraft, t["seams"], t["seamsReached"], t["hookPoints"], t["hookPoints-done"], t["hookPoints-generated"],
            t["hookPoints-open"], t["mods"], t["modsUnsupported"]))
    out += ["", "| Rank | Seam | %s | Hook points | Side | Status |" % " | ".join(versions),
            "|--:|---|%s--:|---|---|" % ("--:|" * len(versions))]
    for rank, row in enumerate(reached, 1):
        counts = " | ".join(str(row["mods"].get(minecraft, "-")) for minecraft in versions)
        out.append("| %d | `%s` | %s | %d | %s | %s |" % (rank, row["id"], counts, row["points"], row["side"], row["status"]))
    out += ["", "## Mods this build can't translate", "",
            "Mods that add values to enums or bring class processors, coremods or a loader of their own." if product == "NeoForge"
            else "Mods that bring coremods or change how Forge's launcher finds and loads them."]
    for minecraft in versions:
        found = results[minecraft]["unsupported"]
        out += ["", "### %s: %d" % (minecraft, len(found))]
        if found:
            out.append("")
            out += ["- %s: %s" % (one["mod"], "; ".join(one["reasons"])) for one in found]
    out += ["", "## Jars that could not be read", "",
            "A mod, a jar inside one or a dependency of which something couldn't be read, with why. What wasn't read isn't counted."]
    for minecraft in versions:
        found = results[minecraft]["skipped"]["jars"]
        out += ["", "### %s: %d" % (minecraft, len(found))]
        if found:
            out.append("")
            out += ["- %s: %s" % (one["jar"], one["reason"]) for one in found]
    out += ["", "## Seams no mod reaches", "", "%d seams." % len(unreached), "", ", ".join(unreached), ""]
    return "\n".join(out)


def write(reasons, page_file, text):
    """Writes a platform's page where it is kept, or beside the results when the run can't say all that it says."""
    if reasons:
        print("Not writing %s: %s" % (os.path.relpath(page_file, game.ROOT), "; ".join(reasons)), file=sys.stderr)
    target = os.path.join(OUT, os.path.basename(page_file)) if reasons else page_file
    with open(target, "w") as f:
        f.write(text)
    print("The ranking is in " + os.path.relpath(target, game.ROOT))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("versions", nargs="*", metavar="minecraft")
    parser.add_argument("--mod-list")
    parser.add_argument("--runtimes", default=game.ROOT)
    options = parser.parse_args()
    known = neoforge_versions() + versions_of("forge")
    unknown = [name for name in options.versions if name not in known]
    if unknown:
        parser.error("no version %s is built; there are %s" % (", ".join(unknown), ", ".join(known)))
    os.makedirs(OUT, exist_ok=True)
    named = options.versions or neoforge_versions()
    neoforge = [name for name in neoforge_versions() if name in named]
    if neoforge:
        results = {name: run(name, options.mod_list, options.runtimes) for name in neoforge}
        write(shortfalls(neoforge, options.mod_list, options.runtimes), PAGE, page(results))
    for minecraft in [name for name in versions_of("forge") if name in named]:
        results = {minecraft: run(minecraft, options.mod_list, options.runtimes)}
        write(shortfalls([minecraft], options.mod_list, options.runtimes, [minecraft]),
              os.path.join(os.path.dirname(PAGE), "SEAMS-%s.md" % minecraft), page(results, "Forge", minecraft))


if __name__ == "__main__":
    try:
        main()
    except (game.GameError, corpus.CorpusError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
