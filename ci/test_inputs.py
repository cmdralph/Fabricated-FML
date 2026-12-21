import os
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import game  # noqa: E402
import inputs  # noqa: E402


class PatchesTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.addCleanup(setattr, game, "CACHE", game.CACHE)
        game.CACHE = os.path.join(self.folder.name, "cache")

    def kit(self, *names):
        path = os.path.join(self.folder.name, "kit.jar")
        with zipfile.ZipFile(path, "w") as jar:
            for name in names:
                jar.writestr(name, "text")
        return path

    def test_only_the_patches_are_taken_out(self):
        folder = inputs.patches("1", self.kit("patches/net/A.java.patch", "config.json"))
        found = [os.path.relpath(os.path.join(r, f), folder) for r, _, files in os.walk(folder) for f in files]
        self.assertEqual({".complete", "net/A.java.patch"}, set(found))

    def test_a_path_out_of_the_folder_is_refused(self):
        with self.assertRaises(game.GameError):
            inputs.patches("1", self.kit("patches/../../../evil.patch"))
        self.assertFalse(os.path.exists(os.path.join(self.folder.name, "evil.patch")))

    def test_a_kit_without_patches_is_refused(self):
        with self.assertRaises(game.GameError):
            inputs.patches("1", self.kit("config.json"))
        self.assertFalse(os.path.exists(os.path.join(game.CACHE, "platform", "patches-1", ".complete")))


if __name__ == "__main__":
    unittest.main()
