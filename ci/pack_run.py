#!/usr/bin/env python3
"""Starts the corpus mods that work alone in one game: ci/pack_run.py <minecraft> [options].

A server first, then a client in the world it left, each several times: the first launch translates, the others show what
a launch costs once everything is in the cache. The mods are those that ci/corpus/results/<minecraft>.json has as working
on both sides, with all they need. Prints how long our part of each launch took and which mods are off beside the others,
with the reason. Fails when the game does, or when a mod isn't even in the report. With --on platform the same mods run on
NeoForge, once unless --launches says more: what fails there too isn't ours. With --probe on both, the platform first, it
also prints where what the mods add to the game differs, and that is a failure too. The platform then launches twice, as
what changes from launch to launch there can't be compared.
Folders: run/<minecraft>/pack-server and pack-client, pack-platform-server and pack-platform-client. Use it through
scripts/heavy.sh.
"""
import argparse
import collections
import json
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import corpus  # noqa: E402
import corpus_run  # noqa: E402
import game  # noqa: E402
import smoke  # noqa: E402

WORKS = ("passed", "unchecked")
# The platform's client shows what mods warn of on a screen that waits for a click, and among fifty mods one always does.
NO_WARNINGS = {"neoforge": "neoforge-client.toml:showLoadWarnings=false", "forge": "forge-client.toml:client.showLoadWarnings=false"}
ORDER = re.compile(r"PROBE order: (.*)")
TOOK = re.compile(r"(\d+) of (\d+) \S+ mods loaded in (\d+) ms \((\d+) translated, (\d+) from the cache\)")


def working(minecraft, pinned, without=()):
    """The mods that work alone on both sides, and what they need, each once."""
    with open(os.path.join(corpus_run.RESULTS, minecraft + ".json")) as f:
        results = json.load(f)
    chosen = {}
    for item in pinned:
        result = results.get(item["slug"], {})
        if item["slug"] in without or any(result.get(side, {}).get("result") not in WORKS for side in ("server", "client")):
            continue
        for entry in corpus_run.needed(item, pinned):
            chosen[entry["project"]] = entry
    return sorted(chosen.values(), key=lambda entry: entry["file"])


def took(lines):
    """What our line in the log says of a launch: {"loaded", "found", "ms", "translated", "cached"}, None without one."""
    found = next(filter(None, map(TOOK.search, lines)), None)
    return dict(zip(("loaded", "found", "ms", "translated", "cached"), map(int, found.groups()))) if found else None


def off(lines, items):
    """The jars of the mods folder that the report has as disabled, with the reason, and those that it doesn't name."""
    disabled, unnamed = {}, []
    for item in items:
        status = corpus_run.reported(lines, item)
        if status is None:
            if not corpus_run.for_fabric(corpus.mod_path(item, game.CACHE)):
                unnamed.append(item["file"])
        elif status[0] == "DISABLED":
            disabled[item["file"]] = status[1]
    return disabled, unnamed


def compared(directory, reference, side, files):
    """Where the probe of a run with these jars found something else than the one in the platform's folder, as lines."""
    theirs, ours = corpus_run.probe_of(reference, side), corpus_run.probe_of(directory, side)
    if ours is None:
        return ["the probe wrote nothing"]
    if theirs is None or mods_in(reference) != sorted(files):
        return ["no run of the same mods on the platform to compare with: run --on platform --probe first"]
    launches = [probe for probe in (corpus_run.probe_of(reference, side, number) for number in (1, 2)) if probe]
    changing = corpus_run.differences(*launches) if len(launches) == 2 else []
    return swapped(order(reference), order(directory)) + corpus_run.described(steady(corpus_run.differences(theirs, ours), changing), 60)


def steady(found, changing):
    """The differences without those in what changes from one launch of the platform to the next, as an item in a random colour."""
    names = {(path, name_of(item)) for _, path, items in changing for item in items}
    count = collections.Counter((kind, path, name_of(item)) for kind, path, items in found for item in items)

    def changes(path, item):
        # As many of them as the platform has: a missing one still counts.
        name = name_of(item)
        return (path, name) in names and count["lacks", path, name] == count["extra", path, name]
    left = [(kind, path, [item for item in items if not changes(path, item)]) for kind, path, items in found]
    return [difference for difference in left if difference[2]]


def name_of(item):
    return re.split("[ =]", item)[0]


def order(directory):
    """The mods as the game has them in its list, by what the probe says in the log of the first launch."""
    said = next(filter(None, map(ORDER.search, check_log.lines_of(directory, "out#1"))), None)
    return said.group(1).split() if said else []


def swapped(theirs, ours):
    """Where the mods that both have come in another order, as lines. Ours has Fabric's in its list too."""
    both = set(theirs) & set(ours)
    pairs = zip([one for one in theirs if one in both], [one for one in ours if one in both])
    first = next((pair for pair in pairs if pair[0] != pair[1]), None)
    return ["the order of the mods: %s where the platform has %s" % (first[1], first[0])] if first else []


def mods_in(reference):
    """The corpus mods that a run on the platform had: all but the probe."""
    return sorted(name for name in os.listdir(os.path.join(reference, "mods")) if name.endswith(".jar") and not name.startswith("ffmlprobe"))


def run_side(minecraft, items, side, options):
    """All launches of a side. Returns the ids of the checks that failed, with the jars nobody speaks of."""
    ours = options.on == "fabric"
    name = "pack-" if ours else "pack-platform-"
    # The harness that quits our client is a Fabric mod; on the platform the probe does it.
    mods = [corpus_run.OURS] + ["harness"] * (side == "client") if ours else []
    if options.probe or side == "client" and not ours:
        mods.append(corpus_run.PROBE_MOD)
    run = {"run": name + side, "side": side, "on": options.on, "config": "", "until": "", "mods": " ".join(mods),
           "commands": "wait PROBE done" if options.probe and side == "server" else "",
           "world": name + "server" if side == "client" else ""}
    directory = smoke.run_folder(minecraft, run["run"])
    smoke.prepare(directory, minecraft, run, options)
    if side == "client":
        corpus_run.add_settings(directory, [NO_WARNINGS[game.VERSIONS["versions"][minecraft]["platform"]]])
    elif options.probe:
        corpus_run.keep_awake(directory)
    for item in items:
        shutil.copy2(corpus.mod_path(item, game.CACHE), os.path.join(directory, "mods", item["file"]))
    without = () if ours else corpus_run.HARNESS
    general = [row for row in check_log.table("checks.tsv")
               if row["id"] in corpus_run.GENERAL and row["id"] not in without and row["side"] in ("*", side)]
    failed = []
    for number in range(1, options.launches + 1):
        smoke.launch(smoke.command(minecraft, run, directory, options), run, directory, number, options)
        if options.probe:
            corpus_run.keep_probe(directory, number)
        out = check_log.lines_of(directory, "out#%d" % number)
        cost = took(out)
        print("%s launch %d: %s" % (side, number, "on the platform" if not ours else "no mod was loaded" if cost is None else
              "%(loaded)d of %(found)d mods in %(ms)d ms, %(translated)d translated, %(cached)d from the cache" % cost), flush=True)
        lost = [row["id"] for row in general
                if not check_log.holds(row["pattern"], check_log.lines_of(directory, row["file"].split("#")[0] + "#%d" % number))[0]]
        if lost:
            print("  FAILED " + ", ".join(lost), flush=True)
            failed += lost
            break
    if not ours:
        return failed
    disabled, unnamed = off(check_log.lines_of(directory, "report"), items)
    for file, reason in sorted(disabled.items()):
        print("  off: %s: %s" % (file, reason[:300]))
    for file in unnamed:
        print("  FAILED the report doesn't name " + file)
    different = compared(directory, os.path.join(os.path.dirname(directory), "pack-platform-" + side), side,
                         [item["file"] for item in items]) if options.probe else []
    for line in different:
        print("  DIFFERS " + line)
    return failed + unnamed + different


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("minecraft")
    parser.add_argument("--side", choices=("server", "client"), action="append", help="only this side; a client needs the server's world")
    parser.add_argument("--on", choices=("fabric", "platform"), default="fabric")
    parser.add_argument("--launches", type=int, help="of each side; 3, and on the platform 1, or 2 with --probe")
    parser.add_argument("--probe", action="store_true", help="compare what the mods add to the game with the platform's run")
    parser.add_argument("--without", action="append", default=[], metavar="SLUG", help="leave this mod out")
    parser.add_argument("--jvm", action="append", default=["-Xmx4G"], help="one more option for Java")
    parser.add_argument("--timeout", type=int, default=600, help="seconds one launch may take")
    options = parser.parse_args()
    if options.launches is None:
        options.launches = 3 if options.on == "fabric" else 2 if options.probe else 1
    if options.on == "platform":
        options.jvm.append("-Dffml.probe.stop=true")
    if options.probe:
        # Each mod's blocks are tried where it runs alone. Those of fifty side by side fill the memory, on NeoForge too.
        options.jvm.append("-Dffml.probe.list=true")
    options.__dict__.update(loader=game.VERSIONS["loader"], fabric_api=None, settle=1, until=None,
                            ticks=300 if options.probe else 100)
    items = working(options.minecraft, corpus.pins(options.minecraft), options.without)
    print("%d jars" % len(items), flush=True)
    failed = []
    for side in options.side or ("server", "client"):
        failed += run_side(options.minecraft, items, side, options)
        if failed:
            break
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
