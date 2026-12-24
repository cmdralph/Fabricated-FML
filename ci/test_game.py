"""Tests of the commands ci/game.py starts games with."""
import os
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import game  # noqa: E402


class ClientTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.jar = os.path.join(folder.name, "client.jar")
        self.write("the game")
        os.makedirs(os.path.join(folder.name, "versions", "1.20.1"))
        for name, value in (("CACHE", folder.name), ("game_jar", lambda *_: self.jar), ("fetch_all", lambda _: None),
                            ("install_assets", lambda _: None), ("libraries", lambda *_: ([], [])),
                            ("java", lambda _: "java"), ("vanilla", lambda _: {
                                "assetIndex": {"id": "5"},
                                "arguments": {"jvm": ["-cp", "${classpath}"], "game": ["--version", "${version_name}"]}})):
            patched = mock.patch.object(game, name, value)
            patched.start()
            self.addCleanup(patched.stop)

    def write(self, text):
        with open(self.jar, "w") as f:
            f.write(text)

    def class_path(self, profile):
        command = game.client_command("1.20.1", {"id": profile, "mainClass": "Main"}, "root", "run", [], None)
        return command[command.index("-cp") + 1]

    def test_the_games_jar_is_named_as_the_profile_is(self):
        # Forge's profile tells its loader to leave out ${version_name}.jar; under another name the game is there twice.
        path = self.class_path("1.20.1-forge-47.4.32")
        self.assertEqual("1.20.1-forge-47.4.32.jar", os.path.basename(path))
        with open(path) as f:
            self.assertEqual("the game", f.read())

    def test_a_copy_that_was_cut_off_is_made_again(self):
        self.write("the")
        self.class_path("1.20.1-forge-47.4.32")
        self.write("the game")
        with open(self.class_path("1.20.1-forge-47.4.32")) as f:
            self.assertEqual("the game", f.read())

    def test_neoforge_finds_the_game_itself(self):
        self.assertEqual("", self.class_path("neoforge-26.3.0.119"))


if __name__ == "__main__":
    unittest.main()
