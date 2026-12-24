"""Tests of the smoke runner's launches and host servers, and of what the test mod's and the network runs must show."""
import argparse
import contextlib
import hashlib
import io
import json
import os
import sys
import tempfile
import time
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import smoke  # noqa: E402

# A client that prints a line and then runs until it is stopped.
STAYS = "import time; print('all done', flush=True); time.sleep(60)"
# What both sides check, and what only a server does.
SHARED_CHECKS = ("registry", "mixin", "access", "event", "friction", "added", "members", "loader", "enums", "builders", "tags")
SERVER_CHECKS = SHARED_CHECKS + ("slide", "underfoot", "push", "loot", "spawning", "blocks", "drown", "bows", "owner",
                                 "worldgen", "anvil", "enchant", "brewing", "remainder", "containers", "chunk", "structure",
                                 "wrapped", "sleeping", "effects", "swimming", "gliding", "boat", "fishing", "picking",
                                 "states", "rails")
CLIENT_CHECKS = SHARED_CHECKS + ("pixel", "keys", "command", "tagupdate", "transition", "button", "payload", "channel", "config",
                                 "large", "bundle", "menu", "spawn", "attachment", "section", "hud", "standalone", "tint",
                                 "screen", "pip", "pools", "sound", "input", "digging", "search", "model", "outline", "baking",
                                 "animation", "overlay", "stencil", "faces", "cracks", "sprites", "particle")
# The same for the Forge test mod on 1.20.1.
FORGE_SHARED_CHECKS = ("registry", "mixin", "access", "event", "friction", "added", "members", "loader", "enums", "tags",
                       "lifecycle", "holder", "subscribers", "latestat")
FORGE_SERVER_CHECKS = FORGE_SHARED_CHECKS + (
    "slide", "push", "loot", "spawning", "blocks", "drown", "worldgen", "anvil", "enchant", "brewing", "remainder",
    "sleeping", "effects", "swimming", "ticks", "configs", "newregistry", "recipes", "advancement", "commands", "trades",
    "capability", "fuel", "living", "fluid", "attributes", "handler", "ticket", "states", "rails", "made", "food",
    "drops")
FORGE_CLIENT_CHECKS = FORGE_SHARED_CHECKS + ("keys", "command", "tagupdate", "transition", "hud", "clientticks",
                                             "screen", "sound", "input", "digging", "search", "tooltip", "standalone",
                                             "model", "baking", "tint", "pixel", "particle", "outline", "overlay",
                                             "faces", "renderlevel", "fog", "picking", "reach", "itemrenderer",
                                             "layers", "reload", "payload", "channel", "menu", "spawn", "large",
                                             "login", "eventchannel", "serverconfig", "posted", "nolayer", "hudbars",
                                             "overlayfail", "overlaystate", "skyfog")
# What only a client shows of the Forge test mod that runs beside Fabric mods.
FORGE_ON_FABRIC_CLIENT_CHECKS = ("unallocated", "keys", "wrapped", "wrapped-layer", "wrapped-item", "wrapped-unallocated")
# What the server of the Forge test mod can only check once a client is there.
FORGE_JOINED_SERVER_CHECKS = ("travel", "payload", "channel", "login", "eventchannel")
# What the test mod that only Fabric can have shows of the network, on every version, on those whose platform keeps an
# encoded answer to the server list, and on 1.20.1.
ON_FABRIC_CHECKS = ("fake-player",)
ON_FABRIC_STATUS_CHECKS = ("status-answer",)
ON_FABRIC_FLUID_CHECKS = ("fluid", "fluid-tag")
ON_FABRIC_TRAVEL_CHECKS = ("fluid-travel",)
FORGE_ON_FABRIC_CHECKS = ("placed-player", "heard-channels", "host-name", "potion-numbers", "told-fuel", "tilling",
                          "biomes", "loot", "forced-chunk", "milk")
# What a server with mods shows of a Fabric mod's side, by the row that looks for it.
HOST_LINES = {"net-attributes": "HARNESS a mob has more than the game's attributes: neoforge:nametag_distance neoforge:swim_speed",
              "net-eyes": "HARNESS eyes under water are in water",
              "net-level-gone": "HARNESS a level out of the server's map ticked 0 times",
              "net-level-added": "HARNESS a level in the server's map ticked 3 times"}
# What a client shows once it has left the server it joined.
LEFT_CHECKS = ("numbers", "particle-numbers")
# What a client without NeoForge and the server with the mod that adds nothing for clients show.
PLAIN_TOLD = "[x] (ffmlplain) ffmlplain sent a joining player what only a NeoForge client can read"
PLAIN_READ = "[x] [System] [CHAT] ffmlplain sent everything"
TRUSTED = "All is as at the last launch, so the cache is not read for damage"
REREAD = "Reading the whole cache, as this launch isn't like the last one: ffmltest-1 is not in the cache any more, or damaged"
MISSING = "[x] (fabric-registry-sync-v0) Registry entry (%s) is missing from local registry (minecraft:item)"
# What the server can only check once a client is there.
JOINED_SERVER_CHECKS = ("payload", "channel", "config", "large")


class LaunchTest(unittest.TestCase):
    def status(self, script, until="", option=None, timeout=20):
        with tempfile.TemporaryDirectory() as folder:
            options = argparse.Namespace(timeout=timeout, until=option, settle=0)
            run = {"side": "client", "until": until, "commands": ""}
            smoke.launch([sys.executable, "-c", script], run, folder, 1, options)
            with open(os.path.join(folder, "status-1.txt")) as f:
                return f.read().strip()

    def test_a_run_stops_its_client_at_its_line(self):
        start = time.time()
        self.assertEqual("exit 0", self.status(STAYS, until="all done"))
        self.assertLess(time.time() - start, 15)

    def test_the_runs_line_wins_over_the_option(self):
        self.assertEqual("exit 0", self.status(STAYS, until="all done", option="never printed"))
        self.assertEqual("exit 0", self.status(STAYS, option="all done"))

    def test_a_client_that_never_shows_the_line_times_out(self):
        self.assertEqual("timeout after 1 s", self.status(STAYS, until="never printed", timeout=1))

    def test_a_client_that_dies_before_the_line_keeps_its_status(self):
        self.assertEqual("exit 3", self.status("raise SystemExit(3)", until="all done"))


class BuildCommandTest(unittest.TestCase):
    def test_every_file_a_run_needs_names_what_builds_it(self):
        self.assertEqual("scripts/build.sh 26.3", smoke.build_command("{platform}/{mc}/build/libs/*.jar", "26.3"))
        self.assertIn("testmods.sh :26.3:build", smoke.build_command("testmods/{mc}/build/libs/ffmltest-*.jar", "26.3"))


class PatternTest(unittest.TestCase):
    def test_a_versions_jars_are_in_its_platforms_folder(self):
        self.assertEqual("neoforge/26.3/build/libs/*.jar", smoke.filled("{platform}/{mc}/build/libs/*.jar", "26.3"))
        self.assertEqual("forge/1.20.1/build/libs/*.jar", smoke.filled("{platform}/{mc}/build/libs/*.jar", "1.20.1"))


class HarnessTest(unittest.TestCase):
    def setUp(self):
        smoke.build_harness.cache_clear()
        self.addCleanup(smoke.build_harness.cache_clear)

    def test_the_harness_is_built_once_before_it_is_used(self):
        with mock.patch.object(smoke.subprocess, "run", return_value=mock.Mock(returncode=0)) as run, \
                mock.patch.object(smoke.glob, "glob", return_value=["harness.jar"]):
            self.assertEqual(["harness.jar"], smoke.resolve_mods("26.3", "harness", None))
            smoke.resolve_mods("26.3", "harness", None)
        self.assertEqual(1, run.call_count)
        self.assertIn(":harness:26.3:build", run.call_args[0][0])

    def test_the_network_mod_is_the_harness_projects_second_jar(self):
        with mock.patch.object(smoke.subprocess, "run", return_value=mock.Mock(returncode=0)) as run, \
                mock.patch.object(smoke.glob, "glob", side_effect=lambda pattern: [pattern]):
            jars = smoke.resolve_mods("26.3", "harness harness-net", None)
        self.assertEqual(1, run.call_count)
        folders = [os.path.relpath(os.path.dirname(jar), smoke.game.ROOT) for jar in jars]
        self.assertEqual([os.path.join("harness", "26.3", "build", name) for name in ("libs", "net-libs")], folders)

    def test_an_old_harness_is_not_used_when_the_new_one_does_not_build(self):
        with mock.patch.object(smoke.subprocess, "run", return_value=mock.Mock(returncode=1)):
            self.assertRaises(smoke.game.GameError, smoke.resolve_mods, "26.3", "harness", None)


class PinnedModTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        for name in ("ROOT", "CACHE"):
            patched = mock.patch.object(smoke.game, name, folder.name)
            patched.start()
            self.addCleanup(patched.stop)
        os.makedirs(os.path.join(folder.name, "ci"))
        pin = {"version": "v1", "file": "mod.jar", "url": "https://cdn.modrinth.com/mod.jar",
               "sha512": hashlib.sha512(b"the mod").hexdigest()}
        with open(os.path.join(folder.name, "ci", "mods.json"), "w") as f:
            json.dump({"mods": {"mod": pin}}, f)
        self.path = os.path.join(folder.name, "mods", "v1", "mod.jar")

    def pinned(self, served):
        with mock.patch.object(smoke.game.urllib.request, "urlopen", return_value=io.BytesIO(served)):
            return smoke.pinned_mod("mod")

    def test_a_wrong_download_does_not_stay_to_fail_the_next_run(self):
        with self.assertRaisesRegex(smoke.game.GameError, "not the pinned file"):
            self.pinned(b"something else")
        self.assertFalse(os.path.exists(self.path))
        self.assertEqual(self.path, self.pinned(b"the mod"))


# A server that is ready, prints a line half a second later, and says what it was told before it ends.
SERVER = """
import sys, time
print('Done (1.0s)! For help, type "help"', flush=True)
time.sleep(0.5)
print("%s", flush=True)
for line in sys.stdin:
    print("told " + line.strip(), flush=True)
    if line.strip() == "stop": break
"""


class ServerLaunchTest(unittest.TestCase):
    def out(self, printed, commands, timeout=20):
        with tempfile.TemporaryDirectory() as folder:
            options = argparse.Namespace(timeout=timeout, until=None, settle=0)
            run = {"side": "server", "until": "", "commands": commands}
            smoke.launch([sys.executable, "-c", SERVER % printed], run, folder, 1, options)
            with open(os.path.join(folder, "out-1.txt")) as out, open(os.path.join(folder, "status-1.txt")) as status:
                return out.read().split("\n"), status.read().strip()

    def test_a_server_is_told_to_stop_after_its_line(self):
        lines, status = self.out("all done", "wait all done ; list")
        self.assertEqual("exit 0", status)
        self.assertEqual(["all done", "told list", "told stop"], lines[1:4])

    def test_a_server_without_a_line_is_told_to_stop_when_ready(self):
        self.assertEqual("exit 0", self.out("something", "list")[1])

    def test_a_server_runs_on_while_its_commands_sleep(self):
        began = time.time()
        lines, status = self.out("all done", "sleep 1.5 ; list")
        self.assertEqual("exit 0", status)
        self.assertEqual(["told list", "told stop"], [line for line in lines if line.startswith("told")])
        self.assertGreater(time.time() - began, 2.5)

    def test_a_server_that_never_prints_its_line_fails(self):
        lines, status = self.out("something", "list ; wait all done", timeout=2)
        self.assertEqual("timeout after 2 s", status)
        self.assertNotIn("told stop", lines)


# A host server: notes what happens to it in a file shared with the client, and is as ill-behaved as it is told to be.
HOST = """
import os, re, sys, time
port = re.search(r"server-port=(\\d+)", open("server.properties").read()).group(1)
open(%(pid)r, "w").write(str(os.getpid()))
def note(text):
    with open(%(events)r, "a") as f:
        f.write(text + "\\n")
behaviour = %(behaviour)r
if behaviour == "dies early":
    raise SystemExit(3)
if behaviour == "never ready":
    time.sleep(60)
note("host ready on " + port)
print('Done (1.0s)! For help, type "help"', flush=True)
if behaviour == "dies later":
    time.sleep(0.5)
    raise SystemExit(0)
for line in sys.stdin:
    note("host told " + line.strip())
    if line.strip() == "stop" and behaviour != "ignores stop":
        break
else:
    time.sleep(60)
"""
# A client that notes the address it was given.
CLIENT = """
import time
time.sleep(%(stays)r)
with open(%(events)r, "a") as f:
    f.write("client joins %(address)s\\n")
"""


class HostTest(unittest.TestCase):
    """A client run with a host, with small scripts for both games."""
    ROWS = [{"run": "host", "side": "server", "on": "fabric", "launches": "1", "mods": "", "world": "made",
             "commands": "say not for a host", "config": "{}", "until": "", "host": "", "damage": ""},
            {"run": "joiner", "side": "client", "on": "fabric", "launches": "1", "mods": "", "world": "",
             "commands": "", "config": "", "until": "", "host": "host", "damage": ""}]

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = folder.name
        self.events, self.pid = os.path.join(self.root, "events"), os.path.join(self.root, "pid")
        world = os.path.join(self.root, "run", "26.3", "made", "world")
        os.makedirs(world)
        open(os.path.join(world, "level.dat"), "w").close()
        self.behaviour, self.stays, self.client = "", 0, None
        for target, name, value in ((smoke.game, "ROOT", self.root), (smoke, "command", self.command)):
            patched = mock.patch.object(target, name, value)
            patched.start()
            self.addCleanup(patched.stop)

    def command(self, minecraft, run, directory, options, server=None):
        if run["side"] == "server":
            script = HOST % {"pid": self.pid, "events": self.events, "behaviour": self.behaviour}
        elif self.client:
            return self.client
        else:
            script = CLIENT % {"events": self.events, "stays": self.stays, "address": server}
        return [sys.executable, "-c", script]

    def play(self, timeout=20):
        options = argparse.Namespace(timeout=timeout, until=None, settle=0, fabric_api=None)
        self.printed = io.StringIO()
        with contextlib.redirect_stdout(self.printed):
            self.directory = smoke.play("26.3", self.ROWS[1], self.ROWS, options)

    def read(self, *path):
        with open(os.path.join(self.root, "run", "26.3", "joiner", *path)) as f:
            return f.read().strip()

    def noted(self):
        with open(self.events) as f:
            return f.read().split("\n")[:-1]

    def assert_host_gone(self):
        with open(self.pid) as f:
            self.assertRaises(ProcessLookupError, os.kill, int(f.read()), 0)

    def test_the_host_is_ready_before_the_client_and_told_to_stop_after_it(self):
        self.play()
        events = self.noted()
        port = events[0].rpartition(" ")[2]
        self.assertEqual(["host ready on " + port, "client joins 127.0.0.1:" + port, "host told stop"], events)
        self.assertEqual("exit 0", self.read("status-1.txt"))
        self.assertEqual("exit 0", self.read("host", "status-1.txt"))
        self.assertIn("Done (1.0s)", self.read("host", "out-1.txt"))
        self.assertEqual("{}", self.read("host", "config", "fabricated-fml.json"))
        self.assertIn("white-list=false", self.read("host", "server.properties").split())
        self.assertTrue(os.path.isfile(os.path.join(self.directory, "host", "world", "level.dat")))
        self.assert_host_gone()

    def test_a_host_that_ends_before_it_is_ready_fails_the_run_without_a_client(self):
        self.behaviour = "dies early"
        with self.assertRaisesRegex(smoke.game.GameError, r"ended before it was ready \(exit 3\)"):
            self.play()
        self.assertEqual("exit 3", self.read("host", "status-1.txt"))
        self.assertFalse(os.path.exists(self.events))

    def test_a_host_that_is_never_ready_is_killed_and_fails_the_run(self):
        self.behaviour = "never ready"
        with self.assertRaisesRegex(smoke.game.GameError, "was not ready after 1 s"):
            self.play(timeout=1)
        self.assertEqual("not ready after 1 s", self.read("host", "status-1.txt"))
        self.assert_host_gone()

    def test_a_host_that_ends_while_the_client_plays_does_not_pass_even_with_status_0(self):
        self.behaviour, self.stays = "dies later", 1.5
        self.play()
        self.assertEqual("exit 0 before it was told to stop", self.read("host", "status-1.txt"))
        self.assertIn("the host server ended while the client played", self.printed.getvalue())
        self.assertIn("host-stopped", self.failed_checks())

    def failed_checks(self):
        checks = [c for c in check_log.table("checks.tsv") if c["id"] == "host-stopped"]
        with contextlib.redirect_stdout(io.StringIO()):
            return check_log.check("26.3", {"run": "joined", "side": "client"}, self.directory, checks)

    def test_a_host_that_does_not_stop_is_killed(self):
        self.behaviour = "ignores stop"
        with mock.patch.object(smoke, "STOP_SECONDS", 1):
            self.play()
        self.assertEqual("did not stop within 1 s", self.read("host", "status-1.txt"))
        self.assert_host_gone()

    def test_one_file_is_damaged_before_the_last_launch(self):
        # Each launch notes what the file is; the first makes it.
        self.client = [sys.executable, "-c", "import os; f = 'made.jar'; os.path.exists(f) or open(f, 'wb').write(b'x' * 8); print(open(f, 'rb').read())"]
        run = dict(self.ROWS[1], host="", launches="3", damage="*.jar")
        with mock.patch.object(self, "ROWS", [self.ROWS[0], run]):
            self.play()
        whole = str(b"x" * 8)
        self.assertEqual([whole, whole, str(b"xx" + bytes(4) + b"xx")], [self.read("out-%d.txt" % number) for number in (1, 2, 3)])

    def test_there_has_to_be_one_file_to_damage(self):
        self.client = [sys.executable, "-c", "pass"]
        with mock.patch.object(self, "ROWS", [self.ROWS[0], dict(self.ROWS[1], host="", launches="2", damage="*.jar")]):
            with self.assertRaisesRegex(smoke.game.GameError, "0 files are"):
                self.play()

    def test_the_host_is_not_left_running_when_the_client_cannot_start(self):
        self.client = [os.path.join(self.root, "no-such-java")]
        with self.assertRaises(FileNotFoundError):
            self.play()
        self.assertEqual("interrupted", self.read("host", "status-1.txt"))
        self.assert_host_gone()


class TestModChecksTest(unittest.TestCase):
    """The rows of ci/checks.tsv for the test mod, on logs made as a good run would write them."""

    def check(self, name, change=lambda files: None, third=lambda files: None, minecraft="26.3"):
        forge = minecraft == "1.20.1"
        server_checks = FORGE_SERVER_CHECKS if forge else SERVER_CHECKS
        client_checks = FORGE_CLIENT_CHECKS if forge else CLIENT_CHECKS
        joined_checks = FORGE_JOINED_SERVER_CHECKS if forge else JOINED_SERVER_CHECKS
        run = next(r for r in check_log.table("runs.tsv") if r["run"] == name)
        lines = ["[x] (ffmltest) [ffmltest] PASS %s SERVER" % c for c in server_checks]
        host = []
        if run["host"]:
            host = lines + ["[x] (ffmltest) [ffmltest] PASS %s SERVER" % c for c in joined_checks]
            host += ["[x] (ffml-harness-net) " + line for line in ("HARNESS large arrived (server)", *HOST_LINES.values())]
            lines = ["[x] (ffml-harness-net) HARNESS large arrived (client)", "[x] (ffml-harness-net) HARNESS tag arrived"]
            lines += ["[x] (ffmltest) [ffmltest] PASS %s CLIENT" % c for c in LEFT_CHECKS]
        if name in ("joined-plain", "joined-vanilla"):
            host.append(PLAIN_TOLD)
            lines.append(PLAIN_READ)
        if run["side"] == "client":
            if not run["host"]:
                lines += ["[x] (ffmltest) [ffmltest] PASS %s SERVER" % c for c in joined_checks]
            lines += ["[x] (ffmltest) [ffmltest] PASS %s CLIENT" % c for c in client_checks]
            lines += ["[ffmltest] DONE CLIENT", "HARNESS joined a world", "HARNESS done after 240 ticks in the world"]
        lines += ["Loading Minecraft 26.3 with Fabric Loader 0.20.1", 'Done (1.0s)! For help, type "help"', TRUSTED]
        if name == "on-fabric-client":
            lines = ["[x] (ffmlon_fabric) [ffmlon_fabric] PASS %s" % c for c in FORGE_ON_FABRIC_CLIENT_CHECKS] + [
                "HARNESS joined a world", "HARNESS done after 240 ticks in the world"] + lines[-3:]
        if name == "refused-plain":
            lines = [lines[-3], MISSING % "ffmlon_fabric:changeling"]
        if name == "joined-vanilla":
            lines = [line for line in lines if "HARNESS" not in line]
        files = {"out": lines, "status": ["exit 0"], "report": [
            "Translated: 0", "[DISABLED] ffmlbroken_link: calls net.minecraft.SharedConstants.ffmlMissingMethod()",
            "[DISABLED] ffmlbroken_mixin: ffmlNoSuchMethod is not in MinecraftServer",
            "[DISABLED] ffmlbroken_dep: needs notinstalled [2,)"]}
        if run["host"]:
            files.update({"host/out": host, "host/status": ["exit 0"]})
        damaged = {"out": [REREAD if line == TRUSTED else line for line in lines],
                   "report": ["Translated: 1"] + files["report"][1:]} if name == "testmod" else {}
        change(files)
        third(damaged)
        with tempfile.TemporaryDirectory() as folder:
            os.mkdir(os.path.join(folder, "host"))
            for number in (1, 2, 3):
                for file, content in {**files, **(damaged if number == 3 else {})}.items():
                    with open(os.path.join(folder, "%s-%d.txt" % (file, number)), "w") as f:
                        f.write("\n".join(content) + "\n")
            checks = [c for c in check_log.table("checks.tsv") if c["file"] != "shot"]
            return check_log.check(minecraft, run, folder, checks)

    def test_a_good_run_of_each_kind_passes(self):
        for name in ("testmod", "testmod-client", "every-hook", "every-hook-client", "broken", "testmod-reference",
                     "testmod-reference-client", "joined", "joined-plain", "joined-vanilla", "refused-plain"):
            self.assertEqual([], self.check(name), name)

    def test_a_class_that_does_not_load_fails(self):
        """The game may only drop what it was doing, and play on."""
        for line in ("java.lang.RuntimeException: Mixin transformation of net.minecraft.class_727 failed",
                     "[17:03:48] [Render thread/ERROR]: Error executing task on Client"):
            self.assertEqual(["no-exception"], self.check("every-hook-client", lambda files: files["out"].append(line)), line)

    def test_a_plain_client_that_did_not_get_what_it_was_sent_fails(self):
        for name in ("joined-plain", "joined-vanilla"):
            self.assertEqual(["plain-read"], self.without(name, "out", PLAIN_READ), name)
            self.assertEqual(["plain-told"], self.without(name, "host/out", PLAIN_TOLD), name)

    def test_a_vanilla_client_that_is_turned_away_fails(self):
        def refused(files):
            files["out"].remove(PLAIN_READ)
            files["status"] = ["timeout after 900 s"]
        self.assertEqual(["client-exit", "plain-read"], self.check("joined-vanilla", refused))

    def test_a_plain_client_that_was_turned_away_over_a_mod_it_needs_nothing_of_fails(self):
        def missed(files):
            files["out"].append(MISSING % "ffmlplain:word")
        self.assertEqual(["plain-nothing-missed"], self.check("joined-plain", missed))

    def test_every_network_check_for_fabrics_mods_counts(self):
        for minecraft, checks in (("1.20.1", ON_FABRIC_CHECKS + ON_FABRIC_FLUID_CHECKS + ON_FABRIC_STATUS_CHECKS + FORGE_ON_FABRIC_CHECKS),
                                  ("26.2", ON_FABRIC_CHECKS + ON_FABRIC_FLUID_CHECKS + ON_FABRIC_TRAVEL_CHECKS + ON_FABRIC_STATUS_CHECKS),
                                  ("26.3", ON_FABRIC_CHECKS + ON_FABRIC_FLUID_CHECKS + ON_FABRIC_TRAVEL_CHECKS),
                                  ("26.4.1", ON_FABRIC_CHECKS + ON_FABRIC_TRAVEL_CHECKS)):
            rows = ["on-fabric-%s" % check for check in checks]

            def failed(missing):
                def shown(files):
                    files["out"] += ["[x] (ffmlon_fabric) [ffmlon_fabric] PASS %s" % c for c in checks if c != missing]
                return [row for row in self.check("on-fabric", shown, minecraft=minecraft) if row in rows]
            self.assertEqual([], failed(None), minecraft)
            for check in checks:
                self.assertEqual(["on-fabric-%s" % check], failed(check), minecraft)
        self.assertNotIn("on-fabric-status-answer", self.check("on-fabric", minecraft="26.3"))

    def test_a_refusal_has_to_name_the_mods_content(self):
        self.assertEqual(["refused-missing"],
                         self.without("refused-plain", "out", MISSING % "ffmlon_fabric:changeling"))

    def test_a_refusal_over_neoforges_own_entries_fails(self):
        def today(files):
            files["out"].append(MISSING % "neoforge:swim_speed")
        self.assertEqual(["refused-not-platform"], self.check("refused-plain", today))

    def test_a_client_that_gets_in_without_the_content_fails(self):
        def joined(files):
            files["out"].append("HARNESS joined a world")
        self.assertEqual(["refused-closed"], self.check("refused-plain", joined))

    def without(self, name, file, ending):
        def drop(files):
            files[file] = [line for line in files[file] if not line.endswith(ending)]
        return self.check(name, drop)

    def test_a_tag_that_did_not_reach_the_joining_client_fails(self):
        for name in ("joined", "joined-plain"):
            def missing(files):
                files["out"] = [line.replace("tag arrived", "tag is missing") for line in files["out"]]
            self.assertEqual(["net-tag"], self.check(name, missing), name)

    def test_a_large_payload_that_did_not_arrive_on_either_side_fails(self):
        for name in ("joined", "joined-plain"):
            self.assertEqual(["net-large-client"], self.without(name, "out", "large arrived (client)"), name)
            self.assertEqual(["net-large-server"], self.without(name, "host/out", "large arrived (server)"), name)

    def test_what_a_fabric_mod_needs_of_the_server_counts(self):
        for name in ("joined", "joined-plain"):
            for row, line in HOST_LINES.items():
                self.assertEqual([row], self.without(name, "host/out", line), name)

    def test_what_the_server_has_to_show_is_read_from_the_host(self):
        self.assertEqual(["ffml-host-payload"], self.without("joined", "host/out", "PASS payload SERVER"))

        def fail(files):
            files["host/out"].append("[ffmltest] FAIL large: it was cut short (SERVER)")
            files["host/status"] = ["exit 1"]
        self.assertEqual(["host-stopped", "ffml-host-no-fail"], self.check("joined", fail))

    def test_every_client_check_of_the_test_mod_counts_when_joining_too(self):
        for check in CLIENT_CHECKS + LEFT_CHECKS:
            self.assertEqual(["ffml-%s-client" % check], self.without("joined", "out", "PASS %s CLIENT" % check), check)

    def test_a_missing_pass_line_fails(self):
        def drop(files):
            files["out"] = [line for line in files["out"] if not line.endswith("PASS slide SERVER")]
        self.assertEqual(["ffml-slide-server", "ffml-again-server"], self.check("testmod", drop))

    def test_a_good_run_of_the_forge_test_mod_passes(self):
        for name in ("testmod", "testmod-client", "testmod-reference", "testmod-reference-client"):
            self.assertEqual([], self.check(name, minecraft="1.20.1"), name)

    def test_every_check_of_the_forge_test_mod_counts(self):
        for run, side, checks in (("testmod-reference", "SERVER", FORGE_SERVER_CHECKS),
                                  ("testmod-reference-client", "CLIENT", FORGE_CLIENT_CHECKS),
                                  ("testmod-reference-client", "SERVER", FORGE_JOINED_SERVER_CHECKS)):
            for check in checks:
                def drop(files):
                    files["out"] = [line for line in files["out"] if not line.endswith("PASS %s %s" % (check, side))]
                self.assertEqual(["ffml-%s-%s" % (check, side.lower())], self.check(run, drop, minecraft="1.20.1"), check)

    def test_every_client_check_beside_a_fabric_mod_counts(self):
        self.assertEqual([], self.check("on-fabric-client", minecraft="1.20.1"))
        for check in FORGE_ON_FABRIC_CLIENT_CHECKS:
            self.assertEqual(["on-fabric-%s-client" % check],
                             self.check("on-fabric-client", lambda files: files.update(
                                 {"out": [line for line in files["out"] if not line.endswith("PASS %s" % check)]}),
                                 minecraft="1.20.1"), check)

    def test_no_check_beside_a_fabric_mod_counts_the_line_of_another(self):
        for minecraft in ("26.1.2", "26.2", "26.3", "26.4.1", "1.20.1"):
            for run, end in (("on-fabric", ""), ("on-fabric-client", "-client")):
                rows = [row["id"] for row in check_log.table("checks.tsv") if row["runs"] == run
                        and check_log.names(row["versions"], minecraft) and not row["id"].endswith("-no-fail")]
                lines = ["[ffmlon_fabric] PASS " + row[len("on-fabric-"):len(row) - len(end)] for row in rows]
                failed = self.check(run, lambda files: files.update({"out": lines}), minecraft=minecraft)
                self.assertEqual([], [row for row in rows if row in failed], minecraft)

    def test_a_wrong_result_beside_a_fabric_mod_fails(self):
        def wrong(files):
            files["out"].append("[x] (ffmlon_fabric) [ffmlon_fabric] FAIL keys: read as up")
        self.assertEqual(["on-fabric-client-no-fail"], self.check("on-fabric-client", wrong, minecraft="1.20.1"))

    def test_a_later_launch_of_the_forge_test_mod_is_counted_by_its_own_number(self):
        def short(files):
            files["out"] = [line for line in files["out"] if not line.endswith("PASS ticket SERVER")]
        self.assertEqual(["ffml-ticket-server", "ffml-again-server-forge"],
                         self.check("testmod", short, minecraft="1.20.1"))
        self.assertEqual(["ffml-ticket-server", "ffml-again-server-joined-forge"],
                         self.check("testmod-client", short, minecraft="1.20.1"))
        self.assertEqual(["ffml-damage-server-forge"], self.check("testmod", third=short, minecraft="1.20.1"))

    def test_a_missing_client_line_of_the_forge_test_mod_fails_the_later_launch_too(self):
        def drop(files):
            files["out"] = [line for line in files["out"] if not line.endswith("PASS hud CLIENT")]
        self.assertEqual(["ffml-hud-client", "ffml-again-client-forge"],
                         self.check("testmod-client", drop, minecraft="1.20.1"))

    def test_a_missing_client_line_fails(self):
        def drop(files):
            files["out"] = [line for line in files["out"] if not line.endswith("PASS event CLIENT")]
        self.assertEqual(["ffml-event-client", "ffml-again-client"], self.check("testmod-client", drop))

    def test_a_payload_that_never_reached_the_server_fails(self):
        def drop(files):
            files["out"] = [line for line in files["out"] if not line.endswith("PASS payload SERVER")]
        self.assertEqual(["ffml-payload-server", "ffml-again-server-joined"], self.check("testmod-client", drop))

    def test_a_wrong_result_fails(self):
        def add(files):
            files["out"].append("[ffmltest] FAIL slide: it did not slide (SERVER)")
        self.assertEqual(["ffml-no-fail"], self.check("broken", add))

    def test_a_disabled_mod_that_ran_or_has_another_reason_fails(self):
        def ran(files):
            files["out"].append("[ffmlbroken_dep] LOADED")
            files["report"][-1] = "[DISABLED] ffmlbroken_dep: unreadable"
        self.assertEqual(["broken-dep", "broken-not-run"], self.check("broken", ran))

    def test_the_mod_in_its_own_language_is_shown_to_run(self):
        def good(files):
            files["out"] += ["[ffmlin_lang] PASS constructed", "[ffmlin_lang] PASS item", "[ffmlin_lang] PASS library-mixin",
                             "[ffmlin_lang] PASS resources", "[ffmlin_lang] DONE"]
            files["report"].append("Mod language: ffmllang 1 (ffmllang-1+26.3.jar)")
        self.assertEqual([], self.check("language", good))
        self.assertEqual(["language-used", "language-constructed", "language-item", "language-library-mixin", "language-resources"],
                         self.check("language"))

    def test_the_real_platform_is_held_to_the_same_for_that_mod(self):
        def good(files):
            files["out"] = [line for line in files["out"] if "Fabric Loader" not in line]
            files["out"] += ["[ffmlin_lang] PASS constructed", "[ffmlin_lang] PASS item", "[ffmlin_lang] PASS library-mixin",
                             "[ffmlin_lang] PASS resources", "[ffmlin_lang] DONE"]
        self.assertEqual([], self.check("language-reference", good))
        self.assertEqual(["language-constructed", "language-item", "language-library-mixin", "language-resources"], self.check("language-reference"))

    def test_a_retranslation_fails(self):
        def translate(files):
            files["report"][0] = "Translated: 1"
        self.assertEqual(["ffml-cached"], self.check("testmod", translate))

    def test_a_second_launch_that_reads_the_whole_cache_fails(self):
        def drop(files):
            files["out"].remove(TRUSTED)
        self.assertEqual(["ffml-cache-trusted"], self.check("testmod", drop))

    def test_a_second_launch_that_is_done_twice_fails(self):
        def add(files):
            files["out"].append(REREAD)
        self.assertEqual(["ffml-launched-once"], self.check("testmod-client", add))

    def test_a_launch_that_does_not_see_the_damaged_file_fails(self):
        def trusts(files):
            files["out"][files["out"].index(REREAD)] = TRUSTED
            files["report"][0] = "Translated: 0"
        self.assertEqual(["ffml-damage-noticed", "ffml-damage-mended"], self.check("testmod", third=trusts))

    def test_a_mod_blamed_for_the_damaged_file_fails(self):
        def blames(files):
            files["out"] = [line for line in files["out"] if "PASS" not in line] + ["Not loading ffmltest-1.jar: it can't be read"]
        self.assertEqual(["ffml-damage-server", "ffml-damage-no-fail"], self.check("testmod", third=blames))


if __name__ == "__main__":
    unittest.main()
