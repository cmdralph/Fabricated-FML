"""Tests of the smoke runner's launches, and of what the test mod's runs have to show."""
import argparse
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
SHARED_CHECKS = ("registry", "mixin", "access", "event", "friction", "added", "members", "enums", "builders", "tags")
SERVER_CHECKS = SHARED_CHECKS + ("slide", "underfoot", "push", "loot", "spawning", "blocks", "drown", "worldgen")
CLIENT_CHECKS = SHARED_CHECKS + ("pixel", "keys", "button", "payload", "channel", "config", "large", "bundle", "menu", "spawn",
                                 "attachment", "section", "hud", "standalone", "tint")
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
        self.assertEqual("scripts/build.sh 26.3", smoke.build_command("neoforge/{mc}/build/libs/*.jar", "26.3"))
        self.assertIn("testmods.sh :26.3:build", smoke.build_command("testmods/{mc}/build/libs/ffmltest-*.jar", "26.3"))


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

    def test_a_server_that_never_prints_its_line_fails(self):
        lines, status = self.out("something", "list ; wait all done", timeout=2)
        self.assertEqual("timeout after 2 s", status)
        self.assertNotIn("told stop", lines)


class TestModChecksTest(unittest.TestCase):
    """The rows of ci/checks.tsv for the test mod, on logs made as a good run would write them."""

    def check(self, name, change=lambda files: None):
        run = next(r for r in check_log.table("runs.tsv") if r["run"] == name)
        lines = ["[x] (ffmltest) [ffmltest] PASS %s SERVER" % c for c in SERVER_CHECKS]
        if run["side"] == "client":
            lines += ["[x] (ffmltest) [ffmltest] PASS %s SERVER" % c for c in JOINED_SERVER_CHECKS]
            lines += ["[x] (ffmltest) [ffmltest] PASS %s CLIENT" % c for c in CLIENT_CHECKS]
            lines += ["[ffmltest] DONE CLIENT", "HARNESS joined a world", "HARNESS done after 240 ticks in the world"]
        lines += ["Loading Minecraft 26.3 with Fabric Loader 0.20.1", 'Done (1.0s)! For help, type "help"']
        files = {"out": lines, "status": ["exit 0"], "report": [
            "Translated: 0", "[DISABLED] ffmlbroken_link: calls net.minecraft.SharedConstants.ffmlMissingMethod()",
            "[DISABLED] ffmlbroken_mixin: ffmlNoSuchMethod is not in MinecraftServer",
            "[DISABLED] ffmlbroken_dep: needs notinstalled [2,)"]}
        change(files)
        with tempfile.TemporaryDirectory() as folder:
            for file, content in files.items():
                for number in (1, 2):
                    with open(os.path.join(folder, "%s-%d.txt" % (file, number)), "w") as f:
                        f.write("\n".join(content) + "\n")
            checks = [c for c in check_log.table("checks.tsv") if c["file"] != "shot"]
            return check_log.check("26.3", run, folder, checks)

    def test_a_good_run_of_each_kind_passes(self):
        for name in ("testmod", "testmod-client", "every-hook", "every-hook-client", "broken", "testmod-reference", "testmod-reference-client"):
            self.assertEqual([], self.check(name), name)

    def test_a_missing_pass_line_fails(self):
        def drop(files):
            files["out"] = [line for line in files["out"] if not line.endswith("PASS slide SERVER")]
        self.assertEqual(["ffml-slide-server", "ffml-again-server"], self.check("testmod", drop))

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
            files["out"] += ["[ffmlin_lang] PASS constructed", "[ffmlin_lang] PASS item", "[ffmlin_lang] DONE"]
            files["report"].append("Mod language: ffmllang 1 (ffmllang-1+26.3.jar)")
        self.assertEqual([], self.check("language", good))
        self.assertEqual(["language-used", "language-constructed", "language-item"], self.check("language"))

    def test_the_real_platform_is_held_to_the_same_for_that_mod(self):
        def good(files):
            files["out"] = [line for line in files["out"] if "Fabric Loader" not in line]
            files["out"] += ["[ffmlin_lang] PASS constructed", "[ffmlin_lang] PASS item", "[ffmlin_lang] DONE"]
        self.assertEqual([], self.check("language-reference", good))
        self.assertEqual(["language-constructed", "language-item"], self.check("language-reference"))

    def test_a_retranslation_fails(self):
        def translate(files):
            files["report"][0] = "Translated: 1"
        self.assertEqual(["ffml-cached"], self.check("testmod", translate))


if __name__ == "__main__":
    unittest.main()
