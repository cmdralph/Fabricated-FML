#!/usr/bin/env python3
"""Starts the corpus mods that work alone in one game: ci/pack_run.py <minecraft> [options].

A server first, then a client in the world it left, each several times: the first launch translates, the others show what
a launch costs once everything is in the cache. The mods are those that ci/corpus/results/<minecraft>.json has as working
on both sides, with all they need. Prints how long our part of each launch took and which mods are off beside the others,
with the reason. Fails when the game does, or when a mod isn't even in the report.
Folders: run/<minecraft>/pack-server and pack-client. Use it through scripts/heavy.sh.
"""
import argparse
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


def run_side(minecraft, items, side, options):
    """All launches of a side. Returns the ids of the checks that failed, with the jars nobody speaks of."""
    run = {"run": "pack-" + side, "side": side, "on": "fabric", "config": "", "until": "", "commands": "",
           "mods": corpus_run.OURS + (" harness" if side == "client" else ""), "world": "pack-server" if side == "client" else ""}
    directory = smoke.run_folder(minecraft, run["run"])
    smoke.prepare(directory, minecraft, run, options)
    for item in items:
        shutil.copy2(corpus.mod_path(item, game.CACHE), os.path.join(directory, "mods", item["file"]))
    general = [row for row in check_log.table("checks.tsv") if row["id"] in corpus_run.GENERAL and row["side"] in ("*", side)]
    failed = []
    for number in range(1, options.launches + 1):
        smoke.launch(smoke.command(minecraft, run, directory, options), run, directory, number, options)
        out = check_log.lines_of(directory, "out#%d" % number)
        cost = took(out)
        print("%s launch %d: %s" % (side, number, "no mod was loaded" if cost is None else
              "%(loaded)d of %(found)d mods in %(ms)d ms, %(translated)d translated, %(cached)d from the cache" % cost), flush=True)
        lost = [row["id"] for row in general
                if not check_log.holds(row["pattern"], check_log.lines_of(directory, row["file"].split("#")[0] + "#%d" % number))[0]]
        if lost:
            print("  FAILED " + ", ".join(lost), flush=True)
            failed += lost
            break
    disabled, unnamed = off(check_log.lines_of(directory, "report"), items)
    for file, reason in sorted(disabled.items()):
        print("  off: %s: %s" % (file, reason[:300]))
    for file in unnamed:
        print("  FAILED the report doesn't name " + file)
    return failed + unnamed


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("minecraft")
    parser.add_argument("--side", choices=("server", "client"), action="append", help="only this side; a client needs the server's world")
    parser.add_argument("--launches", type=int, default=3)
    parser.add_argument("--without", action="append", default=[], metavar="SLUG", help="leave this mod out")
    parser.add_argument("--jvm", action="append", default=["-Xmx4G"], help="one more option for Java")
    parser.add_argument("--timeout", type=int, default=600, help="seconds one launch may take")
    options = parser.parse_args()
    options.__dict__.update(loader=game.VERSIONS["loader"], fabric_api=None, settle=1, until=None, ticks=100)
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
