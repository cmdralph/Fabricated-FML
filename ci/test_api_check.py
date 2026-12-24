"""Tests of what ci/api_check.py gives the tool for a Forge version, and of what it refuses."""
import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import api_check  # noqa: E402

MINECRAFT = "1.20.1"
VERSION = "1.20.1-47.4.32"


class ForgeTest(unittest.TestCase):
    """An installation of Forge's and what the build wrote of it, each file empty."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = folder.name
        self.libraries = os.path.join(self.root, "libraries")
        self.universal = self.put(self.libraries, "net", "minecraftforge", "forge", VERSION, "forge-%s-universal.jar" % VERSION)
        for name in api_check.inputs.FORGE_JARS:
            self.put(self.libraries, "net", "minecraftforge", name, VERSION, "%s-%s.jar" % (name, VERSION))
        self.put(self.libraries, "net", "minecraftforge", "forgespi", "7", "forgespi-7.jar")
        self.put(self.libraries, "net", "minecraftforge", "eventbus", "6", "eventbus-6.jar")
        entries = [("net.minecraftforge:eventbus:6", "eventbus-entry.jar"), ("cpw.mods:modlauncher:10", "modlauncher.jar"),
                   ("com.google:guava:1", "guava.jar")]
        for target, value in (("installed", (self.libraries, entries)), ("vanilla", ["mojang.jar"])):
            patched = mock.patch.object(api_check, target, return_value=value)
            patched.start()
            self.addCleanup(patched.stop)
        for name, value in (("ROOT", self.root), ("CACHE", os.path.join(self.root, "cache"))):
            patched = mock.patch.object(api_check.game, name, value)
            patched.start()
            self.addCleanup(patched.stop)

    def put(self, *path):
        path = os.path.join(*path)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, "w").close()
        return path

    def build(self):
        generated = api_check.generated(MINECRAFT)
        games = [self.put(generated, "games", name) for name in ("client.jar", "server.jar")]
        return games, self.put(generated, "games", "forge", "client", "forge-%s-universal.jar" % VERSION)

    def test_checks_the_renamed_jars_against_the_renamed_game(self):
        games, universal = self.build()
        kind, game, platform, libraries, more = api_check.api(MINECRAFT)
        self.assertEqual(("forge-renamed", games, ["--api", universal]), (kind, game, more))
        # A jar that the build didn't rename is taken as installed, and what finds Forge's own isn't one of its jars.
        self.assertIn(os.path.join(self.libraries, "net", "minecraftforge", "fmlcore", VERSION, "fmlcore-%s.jar" % VERSION), platform)
        self.assertEqual(["modlauncher.jar"], [path for path in platform if not path.startswith(self.root)])
        self.assertNotIn(self.universal, platform)
        self.assertEqual(["modlauncher.jar", "guava.jar", "mojang.jar", self.libraries], libraries)

    def test_says_to_build_the_games_first(self):
        with self.assertRaisesRegex(api_check.game.GameError, r"client.jar is not there: run scripts/build.sh 1.20.1"):
            api_check.api(MINECRAFT)

    def test_there_is_nothing_of_ours_to_check_before_it_is_built(self):
        self.assertIsNone(api_check.ours(MINECRAFT, self.root))

    def test_looks_for_our_runtime_library_in_the_module_of_the_version(self):
        with mock.patch.object(api_check.os.path, "isfile", return_value=False) as isfile:
            api_check.ours(MINECRAFT, self.root)
        isfile.assert_called_once_with(os.path.join(self.root, "forge", MINECRAFT, "build", "runtime", "runtime.jar"))

    def checked(self, own):
        def tool(command, **_):
            with open(command[command.index("--out") + 1], "w") as f:
                json.dump({"classesChecked": 1, "own": own,
                           "totals": {"references": len(own), "missingMembers": 0, "byCause": {}}}, f)

        with mock.patch.object(api_check, "OUT", self.root), mock.patch.object(api_check.game, "java", return_value="java"), \
                mock.patch.object(api_check.subprocess, "run", side_effect=tool), contextlib.redirect_stdout(io.StringIO()):
            api_check.check(MINECRAFT, "1.20.1-ours", ("forge-renamed", ["game.jar"], [], [], []))

    def test_a_reference_of_our_own_that_does_not_resolve_fails_the_run(self):
        self.checked([])
        with self.assertRaisesRegex(api_check.game.GameError, "1 references of our own classes don't resolve, such as a -> b"):
            self.checked(["a -> b"])


if __name__ == "__main__":
    unittest.main()
