#!/usr/bin/env python3
"""Starts each corpus mod alone, with what it needs: ci/corpus_run.py <minecraft> [<slug>...] [options].

A server first, then a client in the world it left. ci/corpus-checks.tsv says what has to be seen of a mod's own work,
and what a run needs for that to be seen. A side that Modrinth lists a mod as unsupported on passes without a check, as
long as all else holds. --part N/M runs the Nth of M shares of the mods, for runs that may not take long.
Results go to ci/corpus/results/<minecraft>.json, or with --on platform, where the real NeoForge or Forge runs the same servers, to
<minecraft>-platform.json. Folders: run/<minecraft>/corpus/<slug>[-platform]-<side>. Use it through scripts/heavy.sh.

With --probe both sides also get the test mod ffmlprobe (testmods/), which writes what a mod has added and what of it works
into probe.json. --on platform, which then runs clients too, keeps that as ci/corpus/probe/<minecraft>/<slug>.platform.json,
and a run on ours passes when it writes the same.
"""
import argparse
import collections
import glob
import json
import os
import re
import shutil
import sys
import time
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import corpus  # noqa: E402
import game  # noqa: E402
import smoke  # noqa: E402

RESULTS = os.path.join(corpus.PINS, "results")
PROBES = os.path.join(corpus.PINS, "probe")
PROBE_MOD = "file:testmods/{mc}/build/libs/ffmlprobe-*.jar"
# Our mod's jar in NeoForge's module; Forge's module is laid out the same under its own name.
OURS = "file:neoforge/{mc}/build/libs/*.jar fabric-api"
# Where a jar describes its mods, for NeoForge and for Forge: the "metadata" of each platform.json.
DESCRIPTIONS = ("META-INF/neoforge.mods.toml", "META-INF/mods.toml")
LINE = re.compile(r"\[([A-Z]+)\] (.*?) \((.*?)\)(?:: (.*))?$")
LANGUAGE = re.compile(r"Mod language: .*? \((.*)\)$")
# Checks of ci/checks.tsv that hold for every game, whatever mods are in it.
GENERAL = ("started", "stopped", "joined", "stayed", "client-exit", "drawn", "no-crash", "no-exception")
# Those of them that need the harness, a Fabric mod, which the platform's client goes without.
HARNESS = ("joined", "stayed", "drawn")
# We ask before a client opens a world whose mods are off; the harness says no, and never gets into the world.
ASKED = r"HARNESS screen \S*MissingModsScreen"
TOML_TABLE = re.compile(r"\s*\[\[?\s*([^\[\]]+?)\s*\]\]?\s*(?:#.*)?$")
TOML_MOD_ID = re.compile(r"""\s*modId\s*=\s*["']([^"']+)["']""")
# What a probe writes that doesn't show a mod to have added anything.
NOT_CONTENT = ("side", "errors", "tried", "commands")
# What a row of ci/corpus-checks.tsv can need of its run, as words name=value in its column "needs".
NEEDS = ("look", "option", "setting", "language")
SETTING = re.compile(r"([\w.-]+\.toml):(\w+=.+)")
MOD_LOADER = re.compile(rb"""(?m)^modLoader[ \t]*=[ \t]*(?:"[^"\n]*"|'[^'\n]*')""")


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
    found = [match for match in map(LINE.match, lines) if match]
    # A jar may hold several mods, or be no more than a box for the jars of some.
    own = [match for match in found if match.group(3) == item["file"]] or \
        [match for match in found if match.group(3).startswith(item["file"] + " > ")]
    if not own and any(match.group(1).split(" > ")[0] == item["file"] for match in map(LANGUAGE.match, lines) if match):
        return "LOADED", ""
    return next(((m.group(1), m.group(4) or "") for m in sorted(own, key=lambda m: m.group(1) != "DISABLED")), None)


def for_fabric(jar):
    """Whether Fabric Loader takes the jar for a mod of its own."""
    try:
        with zipfile.ZipFile(jar) as archive:
            return "fabric.mod.json" in archive.namelist()
    except (OSError, zipfile.BadZipFile):
        return False


def namespaces(jar):
    """The ids of the mods a jar declares itself, which what they add is named after."""
    try:
        with zipfile.ZipFile(jar) as archive:
            descriptions = [archive.read(name).decode("utf-8", "replace")
                            for name in DESCRIPTIONS if name in archive.namelist()]
    except (OSError, zipfile.BadZipFile):
        return set()
    found = set()
    for description in descriptions:
        table = ""
        for line in description.splitlines():
            header, mod = TOML_TABLE.match(line), TOML_MOD_ID.match(line)
            if header:
                table = header.group(1)
            elif mod and table == "mods":
                found.add(mod.group(1))
    return found


def texts(tree):
    """Every name and text in a probe's findings."""
    if isinstance(tree, dict):
        for key, value in tree.items():
            yield key
            yield from texts(value)
    elif isinstance(tree, list):
        for value in tree:
            yield from texts(value)
    elif isinstance(tree, str):
        yield tree


def has_content(found, ids):
    """Whether a probe found anything named after one of these mods; a library it needs doesn't count for it."""
    if not ids:
        return False
    either = "|".join(map(re.escape, sorted(ids)))
    # An id as a namespace, as part of a key mapping's name, or as the name of a config's file.
    named = re.compile(r"(?:^|[ #])(?:%s):|(?:^|\.)(?:%s)\.|^(?:%s)-" % (either, either, either))
    content = {key: value for key, value in found.items() if key not in NOT_CONTENT and not key.startswith("missing_")}
    return any(map(named.search, texts(content)))


def differences(platform, ours, path=()):
    """Where two probes differ, as (kind, path, items): "lacks" what only the platform has, "extra" what only ours has."""
    if isinstance(platform, dict) and isinstance(ours, dict):
        found, lacks, extra = [], [], []
        for key in sorted(set(platform) | set(ours)):
            one, other = platform.get(key), ours.get(key)
            empty = type(one if other is None else other)
            if key in platform and key in ours:
                found += differences(one, other, path + (key,))
            elif (empty is list or empty is dict and not path) and (one or other):
                # A whole part is absent: name what is in it, not only the part.
                found += differences(empty() if one is None else one, empty() if other is None else other, path + (key,))
            else:
                value = other if one is None else one
                text = "" if value in ([], {}) else "=" + (value if isinstance(value, str) else compact(value))
                (lacks if key in platform else extra).append(key + text)
        return found + [(kind, path, items) for kind, items in (("lacks", lacks), ("extra", extra)) if items]
    if isinstance(platform, list) and isinstance(ours, list):
        one, other = collections.Counter(map(str, platform)), collections.Counter(map(str, ours))
        return [(kind, path, sorted(items.elements()))
                for kind, items in (("lacks", one - other), ("extra", other - one)) if items]
    if path[:1] == ("configs",) and listed(platform) and listed(platform) == listed(ours):
        return []
    return [] if platform == ours else [("differs", path, ["%s -> %s" % (compact(platform), compact(ours))])]


def listed(value):
    """What a list in a config holds. Mods fill some from a set, in another order at each launch, on NeoForge too."""
    return sorted(value[1:-1].split(", ")) if isinstance(value, str) and value[:1] + value[-1:] == "[]" else None


def rank(difference):
    """What ours lacks or gets wrong comes first: more errors and more missing models are things it lacks."""
    kind, path, items = difference
    if path and (path[0] == "errors" or path[0].startswith("missing_")):
        kind = {"lacks": "extra", "extra": "lacks"}.get(kind, kind)
    if any("error: " in item for item in items) and kind != "lacks":
        return 0, path
    return {"lacks": 0, "differs": 1, "extra": 2}[kind], path


def described(found, limit=12):
    """The differences in a few short lines."""
    lines = []
    for kind, path, items in sorted(found, key=rank)[:limit]:
        more = " (+%d more)" % (len(items) - 3) if len(items) > 3 else ""
        lines.append("%s %s: %s%s" % (kind, " ".join(path) or "sections", ", ".join(item[:160] for item in items[:3]), more))
    if len(found) > limit:
        lines.append("and %d more differences" % (len(found) - limit))
    return lines


def compact(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"))


def reference_path(minecraft, slug):
    return os.path.join(PROBES, minecraft, slug + ".platform.json")


def references(minecraft, item):
    """What the platform's probes of this version of a mod found, by side."""
    try:
        with open(reference_path(minecraft, item["slug"]), encoding="utf-8") as f:
            kept = json.load(f)
    except FileNotFoundError:
        return {}
    return kept if kept.pop("version", None) == item["version_number"] else {}


def keep_reference(minecraft, item, side, found):
    kept = dict(references(minecraft, item), **{side: found, "version": item["version_number"]})
    path = reference_path(minecraft, item["slug"])
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path + ".new", "w", encoding="utf-8") as f:
        f.write(compact(kept) + "\n")
    os.replace(path + ".new", path)


def keep_probe(directory, launch):
    """Keeps what the probe wrote in this launch, as the next one writes to the same file."""
    try:
        shutil.copyfile(os.path.join(directory, "probe.json"), os.path.join(directory, "probe-%d.json" % launch))
    except FileNotFoundError:
        pass  # which comparing them tells


def probe_of(directory, side, launch=None):
    """The probe.json a run of this side has written, or the one kept of a launch; None when there is none that is whole."""
    try:
        with open(os.path.join(directory, "probe.json" if launch is None else "probe-%d.json" % launch), encoding="utf-8") as f:
            found = json.load(f)
    except (OSError, ValueError):
        return None
    return found if isinstance(found, dict) and found.get("side") == side else None


def probed(minecraft, item, run, directory, result):
    """A run's result, with what its probe shows: the content check passes when ours finds what the platform found."""
    if result["result"] in ("failed", "disabled", "fabric"):
        return result
    side = run["side"]
    found = probe_of(directory, side)
    if found is None:
        return {"result": "failed", "why": "probe: no probe.json"}
    if run["on"] == "platform":
        keep_reference(minecraft, item, side, found)
    kept = references(minecraft, item)
    if side not in kept:
        return dict(result, why="probe: no run of the platform to compare with")
    different = differences(kept[side], found)
    if different:
        lines = described(different)
        return {"result": "failed", "why": "probe: " + lines[0], "differences": lines}
    ids = namespaces(corpus.mod_path(item, game.CACHE))
    # A client has little to name a mod by when all is well; what the mod added shows in the server's probe.
    if not any(has_content(one, ids) for one in kept.values()):
        return result
    return {"result": "passed", "checks": result.get("checks", []) + ["probe"]}


def outcome(minecraft, item, run, directory, rows):
    """What a side's run shows: {"result", "why" or "checks"}.

    disabled: we turned the mod off and the game runs. failed: the game or a check of the mod did not do as it should.
    unchecked: all went well, but nothing looks at the mod's own work, or only at its loading. passed: something did, and
    it was there, or "nothing_to_see" says why there is nothing of the mod's to look for on this side.
    fabric: the jar is for both platforms, and Fabric Loader runs it, not we.
    """
    lines = check_log.lines_of(directory, "report") if run["on"] == "fabric" else []
    status = reported(lines, item)
    if run["on"] == "fabric" and status is None and for_fabric(corpus.mod_path(item, game.CACHE)):
        return {"result": "fabric", "why": "the jar is a Fabric mod too, so Fabric Loader runs it"}
    off = status is not None and status[0] == "DISABLED"
    without = HARNESS if run["on"] == "platform" else ()
    general = [row for row in check_log.table("checks.tsv")
               if row["id"] in GENERAL and row["id"] not in without and row["side"] in ("*", run["side"])]
    lost = [row["id"] for row in general if not check_log.holds(row["pattern"], check_log.lines_of(directory, row["file"]))[0]]
    if off and set(lost) <= set(HARNESS) and check_log.holds(ASKED, check_log.lines_of(directory, "out"))[0]:
        lost = []
    if lost:
        return {"result": "failed", "why": ", ".join(lost)}
    if run["on"] == "fabric" and status is None:
        return {"result": "failed", "why": "the report doesn't name it"}
    if off:
        return {"result": "disabled", "why": status[1][:300]}
    lost = [row["id"] for row in rows if not check_log.holds(row["pattern"], check_log.lines_of(directory, row["file"]))[0]]
    if lost:
        return {"result": "failed", "why": ", ".join(lost)}
    if rows:
        checks = [row["id"] for row in rows]
        if all(row.get("proves") == "load" for row in rows):
            return {"result": "unchecked", "checks": checks, "why": "its checks show no more than that it loads"}
        return {"result": "passed", "checks": checks}
    if item.get(run["side"] + "_side") == "unsupported":
        return {"result": "passed", "nothing_to_see": "Modrinth lists the mod as unsupported on the " + run["side"]}
    return {"result": "unchecked"}


def checks_of(rows, slug, minecraft, side):
    return [row for row in rows if row["mod"] == slug and row["side"] == side and check_log.names(row["versions"], minecraft)]


def needs(rows):
    """What checks need of their run: the values asked for under each name of NEEDS."""
    asked = {name: [] for name in NEEDS}
    for row in rows:
        for word in row.get("needs", "").split():
            name, _, value = word.partition("=")
            if name not in asked or not value or name == "setting" and not SETTING.fullmatch(value):
                raise ValueError("%s needs %r, which no run can give" % (row["id"], word))
            asked[name].append(value)
    return asked


def set_options(directory, wanted):
    """Puts key:value lines into a client's options.txt, in place of those the run's folder was made with."""
    path = os.path.join(directory, "options.txt")
    with open(path) as f:
        lines = f.read().splitlines()
    keys = {line.partition(":")[0] for line in wanted}
    with open(path, "w") as f:
        f.write("\n".join([line for line in lines if line.partition(":")[0] not in keys] + wanted) + "\n")


def add_settings(directory, wanted):
    """Puts file:key=value lines into the platform's settings, which fill in the rest themselves."""
    os.makedirs(os.path.join(directory, "config"), exist_ok=True)
    for one in wanted:
        name, line = SETTING.fullmatch(one).groups()
        with open(os.path.join(directory, "config", name), "a") as f:
            f.write(line + "\n")


def keep_awake(directory):
    """An empty server stops ticking after a minute, which a large mod's probe may take."""
    with open(os.path.join(directory, "server.properties"), "a") as f:
        f.write("pause-when-empty-seconds=0\n")


def speak(directory, language):
    """Has the probe in a run's folder loaded by another mod language than javafml, by rewriting its mods.toml."""
    for jar in glob.glob(os.path.join(directory, "mods", "ffmlprobe-*.jar")):
        with zipfile.ZipFile(jar) as archive:
            entries = [(entry, archive.read(entry)) for entry in archive.infolist()]
        with zipfile.ZipFile(jar, "w") as archive:
            for entry, data in entries:
                if entry.filename in DESCRIPTIONS:
                    data, count = MOD_LOADER.subn(lambda _: b'modLoader="%s"' % language.encode(), data)
                    if not count:
                        raise game.GameError("%s has no modLoader line to change" % jar)
                archive.writestr(entry, data)


def run_side(minecraft, item, pinned, side, rows, options):
    suffix = "-platform" if options.on == "platform" else ""
    name = item["slug"] + suffix
    ours = options.on == "fabric"
    asked = needs(rows)
    probe = options.probe or asked["look"] or asked["language"]
    # The platform's recordings are of the probe as a javafml mod; in another language only the checks read its run.
    compared = options.probe and not asked["language"]
    mod_jar = OURS.replace("neoforge", game.VERSIONS["versions"][minecraft]["platform"])
    # A server is told to stop only once the probe is through; the platform's client has nothing else that stops it.
    first = ["wait PROBE done"] if compared and side == "server" else []
    run = {"run": os.path.join("corpus", name + "-" + side), "side": side, "on": options.on, "config": "",
           "until": "PROBE done" if options.probe and side == "client" and not ours else "",
           "mods": " ".join(filter(None, [mod_jar if ours else "", "harness" if side == "client" and ours else "",
                                          PROBE_MOD if probe else ""])),
           "world": os.path.join("corpus", name + "-server") if side == "client" else "",
           "commands": " ; ".join(filter(None, first + [row["commands"] for row in rows]))}
    directory = smoke.run_folder(minecraft, run["run"])
    smoke.prepare(directory, minecraft, run, options)
    if asked["option"] and side == "client":
        set_options(directory, asked["option"])
    if asked["setting"]:
        add_settings(directory, asked["setting"])
    for language in asked["language"][:1]:
        speak(directory, language)
    if compared and side == "server":
        keep_awake(directory)
    for entry in needed(item, pinned):
        source = corpus.mod_path(entry, game.CACHE)
        if not os.path.isfile(source):
            raise game.GameError("%s is not there: fetch it with ci/corpus.py fetch %s" % (source, minecraft))
        shutil.copy2(source, os.path.join(directory, "mods", entry["file"]))
    started = options
    if asked["look"]:
        looks = "-Dffml.probe.look=" + ",".join(sorted(set(asked["look"])))
        started = argparse.Namespace(**dict(vars(options), jvm=options.jvm + [looks]))
    smoke.launch(smoke.command(minecraft, run, directory, started), run, directory, 1, started)
    result = outcome(minecraft, item, run, directory, rows)
    return probed(minecraft, item, run, directory, result) if compared else result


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


def part(text):
    """N/M as (N, M): the Nth of M parts."""
    found = re.match(r"(\d+)/(\d+)$", text)
    number, count = map(int, found.groups()) if found else (0, 0)
    if not 1 <= number <= count:
        raise argparse.ArgumentTypeError("%r is no part; 1/2 is the first of two" % text)
    return number, count


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("minecraft")
    parser.add_argument("slugs", nargs="*")
    parser.add_argument("--on", choices=("fabric", "platform"), default="fabric")
    parser.add_argument("--side", choices=("server", "client"), action="append", help="only this side; a client needs the server's world")
    parser.add_argument("--probe", action="store_true", help="compare what the probe finds with the platform's")
    parser.add_argument("--timeout", type=int, default=240, help="seconds one launch may take")
    parser.add_argument("--part", type=part, default=(1, 1), metavar="N/M", help="only the Nth of M equal shares of the mods")
    options = parser.parse_args()
    if options.on == "platform" and "client" in (options.side or ()) and not options.probe:
        parser.error("a client needs the harness, which is a Fabric mod, or --probe")
    # The harness's ticks are the probe's time in a client's world.
    options.__dict__.update(loader=game.VERSIONS["loader"], fabric_api=None, settle=1, until=None, jvm=[],
                            ticks=300 if options.probe else 100)
    pinned = corpus.pins(options.minecraft)
    slugs = {item["slug"] for item in pinned}
    unknown = sorted(set(options.slugs) - slugs)
    if unknown:
        parser.error("not in the corpus of %s: %s" % (options.minecraft, ", ".join(unknown)))
    rows = check_log.table("corpus-checks.tsv")
    wrong = sorted({row["mod"] for row in rows if check_log.names(row["versions"], options.minecraft)} - slugs)
    if wrong:
        parser.error("ci/corpus-checks.tsv has checks for mods that are not in the corpus: " + ", ".join(wrong))
    try:
        needs(rows)
    except ValueError as error:
        parser.error("ci/corpus-checks.tsv: %s" % error)
    # A word nobody reads would count a check of no more than a mod's loading as one of its work.
    odd = [row["id"] for row in rows if row.get("proves", "") not in ("", "load")]
    if odd:
        parser.error('ci/corpus-checks.tsv: "proves" is empty or "load", not as in ' + ", ".join(odd))
    with open(os.path.join(corpus.PINS, options.minecraft + ".json")) as f:
        mods = json.load(f)["mods"]
    failed = 0
    number, count = options.part
    # Every Mth mod, so that the parts are equally long and each holds some of every kind.
    for item in [item for item in mods if not options.slugs or item["slug"] in options.slugs][number - 1::count]:
        result = {}
        sides = ("server",) if options.on == "platform" and not options.probe else ("server", "client")
        for side in options.side or sides:
            start = time.time()
            try:
                result[side] = run_side(options.minecraft, item, pinned, side,
                                        checks_of(rows, item["slug"], options.minecraft, side), options)
            except game.GameError as error:
                result[side] = {"result": "failed", "why": "setup: %s" % error}
            print("%-9s %s %s (%.0f s) %s" % (result[side]["result"], item["slug"], side, time.time() - start,
                                              result[side].get("why", result[side].get("nothing_to_see", ""))[:160]),
                  flush=True)
            for line in result[side].get("differences", ()):
                print("          " + line)
        failed += any(one["result"] == "failed" for one in result.values())
        store(options.minecraft, options.on, item["slug"], dict(result, version=item["version_number"]))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
