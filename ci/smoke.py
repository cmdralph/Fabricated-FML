#!/usr/bin/env python3
"""Boots real games for one Minecraft version and checks their logs: ci/smoke.py <minecraft> [<run>...] [options].

Without run names it makes the runs ci/runs.tsv marks as default. Each run has its folder, run/<minecraft>/<run>, made
anew every time. Exit status 1 means a check failed. Use scripts/boot.sh, which holds the heavy-job lock.
"""
import argparse
import functools
import glob
import hashlib
import json
import os
import queue
import re
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import game  # noqa: E402

READY = re.compile(r"Done \([0-9.,]+s\)! For help")
# A client that shows one of these never reaches the world.
DEAD_END = re.compile(r"HARNESS screen \S*(ErrorScreen|DisconnectedScreen|ConfirmScreen|AlertScreen|BackupConfirmScreen)")
REPORT = os.path.join("logs", "fabricated-fml-report.txt")


def pinned_mod(name):
    """A published mod, exactly as ci/mods.json pins it: {version id, file, url, sha512}."""
    with open(os.path.join(game.ROOT, "ci", "mods.json")) as f:
        pin = json.load(f)["mods"][name]
    path = os.path.join(game.CACHE, "mods", pin["version"], pin["file"])
    game.fetch(pin["url"], path)
    with open(path, "rb") as f:
        digest = hashlib.sha512(f.read()).hexdigest()
    if digest != pin["sha512"]:
        # fetch keeps whatever is there, so a wrong file would fail every run from now on.
        os.remove(path)
        raise game.GameError("%s was not the pinned file and is removed; run again to fetch it" % path)
    return path


def build_command(pattern, minecraft):
    """What builds the jars a run's file pattern names."""
    if pattern.startswith("neoforge/"):
        return "scripts/build.sh %s" % minecraft
    return "scripts/heavy.sh scripts/testmods.sh :%s:build" % minecraft


@functools.lru_cache(maxsize=None)
def build_harness(minecraft):
    """An old harness would fail checks that are newer. This takes two seconds when nothing changed."""
    script = os.path.join(game.ROOT, "scripts", "gradle.sh")
    command = [script, "-Pffml.mc=" + minecraft, "-q", ":harness:%s:build" % minecraft]
    if subprocess.run(command, stdout=sys.stderr).returncode:
        raise game.GameError("The harness for %s doesn't build" % minecraft)


def resolve_mods(minecraft, spec, options):
    paths = []
    for word in spec.split():
        if word == "fabric-api":
            paths.append(game.fabric_api(minecraft, options.fabric_api))
            continue
        if word.startswith("pinned:"):
            paths.append(pinned_mod(word.partition(":")[2]))
            continue
        if word == "harness":
            build_harness(minecraft)
        pattern = "harness/{mc}/build/libs/*.jar" if word == "harness" else word.partition(":")[2]
        found = [p for p in glob.glob(os.path.join(game.ROOT, pattern.format(mc=minecraft)))
                 if not p.endswith("-sources.jar")]
        if not found:
            raise game.GameError("Nothing matches %s: build it first (%s)" % (pattern, build_command(pattern, minecraft)))
        paths.extend(found)
    return paths


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def prepare(directory, minecraft, run, options):
    if os.path.isdir(directory):
        shutil.rmtree(directory)
    os.makedirs(os.path.join(directory, "mods"))
    for path in resolve_mods(minecraft, run["mods"], options):
        shutil.copy2(path, os.path.join(directory, "mods"))
    if run["config"]:
        os.makedirs(os.path.join(directory, "config"))
        with open(os.path.join(directory, "config", "fabricated-fml.json"), "w") as f:
            f.write(run["config"])
    if run["world"]:
        world = os.path.join(os.path.dirname(directory), run["world"], "world")
        if not os.path.isfile(os.path.join(world, "level.dat")):
            raise game.GameError("The run %s has left no world: make it first" % run["world"])
        shutil.copytree(world, os.path.join(directory, *(["saves", "world"] if run["side"] == "client" else ["world"])),
                        ignore=shutil.ignore_patterns("session.lock"))
    if run["side"] == "server":
        with open(os.path.join(directory, "eula.txt"), "w") as f:
            f.write("eula=true\n")
        with open(os.path.join(directory, "server.properties"), "w") as f:
            f.write("server-ip=127.0.0.1\nserver-port=%d\nonline-mode=false\nlevel-seed=fabricated\nview-distance=4\n"
                    "simulation-distance=4\nspawn-protection=0\nsync-chunk-writes=false\ngamemode=creative\n"
                    "difficulty=peaceful\n" % free_port())
        return
    with open(os.path.join(directory, "options.txt"), "w") as f:
        # No first-start screens, no sound, and the game runs on while another window has the focus.
        f.write("onboardAccessibility:false\nskipMultiplayerWarning:true\njoinedFirstServer:true\ntutorialStep:none\n"
                "pauseOnLostFocus:false\nsoundCategory_master:0.0\nrenderDistance:4\nmaxFps:60\nnarrator:0\n")


def command(minecraft, run, directory, options):
    client = run["side"] == "client"
    jvm = ["-Xmx2G", "-Dffml.harness.ticks=%d" % options.ticks] + options.jvm
    world = "world" if run["world"] else None
    if run["on"] == "platform":
        return (game.platform_client(minecraft, directory, jvm, world) if client
                else game.platform_server(minecraft, directory, jvm))
    return (game.fabric_client(minecraft, options.loader, directory, jvm, world) if client
            else game.fabric_server(minecraft, options.loader, directory, jvm))


def launch(argv, run, directory, number, options):
    """Runs the game once: its console goes to out-<n>.txt, how it ended to status-<n>.txt."""
    lines = queue.Queue()
    # The windows of 26.3 and later (SDL) come up behind the one in use.
    environment = dict(os.environ, SDL_WINDOW_ACTIVATE_WHEN_SHOWN="0")
    process = subprocess.Popen(argv, cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, env=environment)

    def read():
        with open(os.path.join(directory, "out-%d.txt" % number), "wb") as out:
            for line in iter(process.stdout.readline, b""):
                out.write(line)
                out.flush()
                lines.put(line.decode("utf-8", "replace"))
        lines.put(None)

    def say(text):
        try:
            process.stdin.write(text.encode() + b"\n")
            process.stdin.flush()
        except OSError:
            pass  # the server is gone; its status tells

    reader = threading.Thread(target=read, daemon=True)
    reader.start()
    deadline = time.time() + options.timeout
    until = run["until"] or options.until
    until = re.compile(until) if until else None
    commands = list(filter(None, run["commands"].split(" ; "))) + ["stop"]
    answered = False  # a client that opens a world despite a warning gets Fabric API's too
    reason, open_console, awaited = None, True, READY if run["side"] == "server" else None
    while open_console:
        try:
            line = lines.get(timeout=max(0.1, deadline - time.time()))
        except queue.Empty:
            reason = "timeout after %d s" % options.timeout
            break
        if line is None:
            open_console = False
        elif awaited and awaited.search(line):
            awaited = None
            time.sleep(options.settle)
            while commands and not awaited:
                text = commands.pop(0)
                if text.startswith("wait "):
                    awaited = re.compile(text[len("wait "):])
                    continue
                say(text)
                time.sleep(1)
            if not commands:
                deadline = min(deadline, time.time() + 90)
        elif "HARNESS presses" in line:
            answered = True
        elif run["side"] == "client" and (not answered and DEAD_END.search(line) or until and until.search(line)):
            reason = "stopped at: " + line.strip() if DEAD_END.search(line) else "exit 0"
            break
    if reason and process.poll() is None:
        process.send_signal(signal.SIGTERM)
        try:
            process.wait(20)
        except subprocess.TimeoutExpired:
            process.kill()
    code = process.wait()
    reader.join(10)
    with open(os.path.join(directory, "status-%d.txt" % number), "w") as f:
        f.write((reason or "exit %d" % code) + "\n")
    report = os.path.join(directory, REPORT)
    if os.path.isfile(report):
        shutil.copy2(report, os.path.join(directory, "report-%d.txt" % number))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("minecraft")
    parser.add_argument("runs", nargs="*")
    parser.add_argument("--loader", default=game.VERSIONS["loader"], help="Fabric Loader version")
    parser.add_argument("--fabric-api", help="Fabric API version")
    parser.add_argument("--timeout", type=int, default=300, help="seconds one launch may take")
    parser.add_argument("--settle", type=float, default=3, help="seconds a server runs before its commands")
    parser.add_argument("--ticks", type=int, default=200, help="ticks a client stays before the screenshot")
    parser.add_argument("--until", help="stop a client, as passed, at a line matching this; a run's own until wins")
    parser.add_argument("--jvm", action="append", default=[], help="another JVM argument")
    options = parser.parse_args()
    if options.minecraft not in game.VERSIONS["versions"]:
        parser.error("ci/versions.json has no version " + options.minecraft)
    rows = [r for r in check_log.table("runs.tsv") if check_log.names(r["versions"], options.minecraft)]
    unknown = set(options.runs) - {r["run"] for r in rows}
    if unknown:
        parser.error("no run %s for %s" % (", ".join(sorted(unknown)), options.minecraft))
    chosen = [r for r in rows if (r["run"] in options.runs if options.runs else r["default"] == "yes")]
    failures = {}
    for run in chosen:
        directory = os.path.join(game.ROOT, "run", options.minecraft, run["run"])
        start = time.time()
        print("== %s %s" % (options.minecraft, run["run"]), flush=True)
        try:
            prepare(directory, options.minecraft, run, options)
            argv = command(options.minecraft, run, directory, options)
            for number in range(1, int(run["launches"]) + 1):
                launch(argv, run, directory, number, options)
            failed = check_log.check(options.minecraft, run, directory)
        except game.GameError as error:
            print("  FAIL %s" % error)
            failed = ["setup"]
        print("   %s in %.0f s" % ("FAILED" if failed else "passed", time.time() - start), flush=True)
        if failed:
            failures[run["run"]] = failed
    for name, failed in failures.items():
        print("%s %s: %d check(s) failed: %s" % (options.minecraft, name, len(failed), ", ".join(failed)))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
