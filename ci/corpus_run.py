#!/usr/bin/env python3
"""Starts each corpus mod alone, with what it needs: ci/corpus_run.py <minecraft> [<slug>...] [options].

A server first, then a client in the world it left. ci/corpus-checks.tsv says what has to be seen of a mod's own work.
Results go to ci/corpus/results/<minecraft>.json, or with --on platform, where the real NeoForge runs the same servers, to
<minecraft>-platform.json. Folders: run/<minecraft>/corpus/<slug>[-platform]-<side>. Use it through scripts/heavy.sh.
"""
import argparse
import json
import os
import re
import shutil
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import corpus  # noqa: E402
import game  # noqa: E402
import smoke  # noqa: E402

RESULTS = os.path.join(corpus.PINS, "results")
OURS = "file:neoforge/{mc}/build/libs/*.jar fabric-api"
LINE = re.compile(r"\[([A-Z]+)\] (.*?) \((.*?)\)(?:: (.*))?$")
# Checks of ci/checks.tsv that hold for every game, whatever mods are in it.
GENERAL = ("started", "stopped", "joined", "stayed", "client-exit", "drawn", "no-crash", "no-exception")


def needed(item, pinned):
    """An entry and all it requires, each once."""
    by_project = {entry["project"]: entry for entry in pinned}
    found, open_ones = {}, [item]
    while open_ones:
        entry = open_ones.pop()
        if entry["project"] in found:
            continue
        found[entry["project"]] = entry
        open_ones.extend(by_project[project] for project in entry["dependencies"] if project in by_project)
    return list(found.values())


def reported(lines, item):
    """What the report says of a jar of the mods folder, its status and the reason; None when it doesn't name it."""
    found = [match for match in map(LINE.match, lines) if match and match.group(3) == item["file"]]
    # A jar may hold several mods.
    return next(((m.group(1), m.group(4) or "") for m in sorted(found, key=lambda m: m.group(1) != "DISABLED")), None)


def outcome(minecraft, item, run, directory, rows):
    """What a side's run shows: {"result", "why" or "checks"}.

    disabled: we turned the mod off and the game runs. failed: the game or a check of the mod did not do as it should.
    unchecked: all went well, but nothing looks at the mod's own work. passed: something did, and it was there.
    """
    general = [row for row in check_log.table("checks.tsv") if row["id"] in GENERAL and row["side"] in ("*", run["side"])]
    lost = [row["id"] for row in general if not check_log.holds(row["pattern"], check_log.lines_of(directory, row["file"]))[0]]
    if lost:
        return {"result": "failed", "why": ", ".join(lost)}
    if run["on"] == "fabric":
        status = reported(check_log.lines_of(directory, "report"), item)
        if status is None:
            return {"result": "failed", "why": "the report doesn't name it"}
        if status[0] == "DISABLED":
            return {"result": "disabled", "why": status[1][:300]}
    lost = [row["id"] for row in rows if not check_log.holds(row["pattern"], check_log.lines_of(directory, row["file"]))[0]]
    if lost:
        return {"result": "failed", "why": ", ".join(lost)}
    return {"result": "passed", "checks": [row["id"] for row in rows]} if rows else {"result": "unchecked"}


def checks_of(rows, slug, minecraft, side):
    return [row for row in rows if row["mod"] == slug and row["side"] == side and check_log.names(row["versions"], minecraft)]


def run_side(minecraft, item, pinned, side, rows, options):
    suffix = "-platform" if options.on == "platform" else ""
    name = item["slug"] + suffix
    run = {"run": os.path.join("corpus", name + "-" + side), "side": side, "on": options.on, "config": "", "until": "",
           "mods": " ".join(filter(None, [OURS if options.on == "fabric" else "", "harness" if side == "client" else ""])),
           "world": os.path.join("corpus", name + "-server") if side == "client" else "",
           "commands": " ; ".join(filter(None, (row["commands"] for row in rows)))}
    directory = os.path.join(game.ROOT, "run", minecraft, run["run"])
    # prepare looks for the world beside the run's folder.
    run["world"] = os.path.basename(run["world"])
    smoke.prepare(directory, minecraft, run, options)
    for entry in needed(item, pinned):
        source = corpus.mod_path(entry, game.CACHE)
        if not os.path.isfile(source):
            raise game.GameError("%s is not there: fetch it with ci/corpus.py fetch %s" % (source, minecraft))
        shutil.copy2(source, os.path.join(directory, "mods", entry["file"]))
    smoke.launch(smoke.command(minecraft, run, directory, options), run, directory, 1, options)
    return outcome(minecraft, item, run, directory, rows)


def store(minecraft, on, slug, result):
    """Written after each mod, so that a run that is stopped loses nothing."""
    os.makedirs(RESULTS, exist_ok=True)
    path = os.path.join(RESULTS, minecraft + ("-platform" if on == "platform" else "") + ".json")
    results = {}
    if os.path.isfile(path):
        with open(path) as f:
            results = json.load(f)
    results[slug] = result
    with open(path + ".new", "w") as f:
        json.dump(results, f, indent=1, sort_keys=True)
        f.write("\n")
    os.replace(path + ".new", path)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("minecraft")
    parser.add_argument("slugs", nargs="*")
    parser.add_argument("--on", choices=("fabric", "platform"), default="fabric")
    parser.add_argument("--side", choices=("server", "client"), action="append", help="only this side; a client needs the server's world")
    parser.add_argument("--timeout", type=int, default=240, help="seconds one launch may take")
    options = parser.parse_args()
    if options.on == "platform" and "client" in (options.side or ()):
        parser.error("a client needs the harness, which is a Fabric mod")
    options.__dict__.update(loader=game.VERSIONS["loader"], fabric_api=None, settle=1, ticks=100, until=None, jvm=[])
    pinned = corpus.pins(options.minecraft)
    slugs = {item["slug"] for item in pinned}
    unknown = sorted(set(options.slugs) - slugs)
    if unknown:
        parser.error("not in the corpus of %s: %s" % (options.minecraft, ", ".join(unknown)))
    rows = check_log.table("corpus-checks.tsv")
    wrong = sorted({row["mod"] for row in rows if check_log.names(row["versions"], options.minecraft)} - slugs)
    if wrong:
        parser.error("ci/corpus-checks.tsv has checks for mods that are not in the corpus: " + ", ".join(wrong))
    with open(os.path.join(corpus.PINS, options.minecraft + ".json")) as f:
        mods = json.load(f)["mods"]
    failed = 0
    for item in mods:
        if options.slugs and item["slug"] not in options.slugs:
            continue
        result = {}
        for side in options.side or (("server",) if options.on == "platform" else ("server", "client")):
            start = time.time()
            try:
                result[side] = run_side(options.minecraft, item, pinned, side,
                                        checks_of(rows, item["slug"], options.minecraft, side), options)
            except game.GameError as error:
                result[side] = {"result": "failed", "why": "setup: %s" % error}
            print("%-9s %s %s (%.0f s) %s" % (result[side]["result"], item["slug"], side, time.time() - start,
                                              result[side].get("why", "")[:160]), flush=True)
        failed += any(one["result"] == "failed" for one in result.values())
        store(options.minecraft, options.on, item["slug"], dict(result, version=item["version_number"]))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
