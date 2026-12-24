import contextlib
import hashlib
import io
import json
import os
import subprocess
import sys
import tempfile
import time
import unittest
import urllib.request
import zipfile
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import game  # noqa: E402
import inputs  # noqa: E402
import names_inputs  # noqa: E402

FORGE = game.VERSIONS["versions"]["1.20.1"]["platform_version"]
LOADER = game.VERSIONS["loader"]


def sha1(data):
    return hashlib.sha1(data).hexdigest()


def zipped(files):
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w") as jar:
        for name, content in files.items():
            jar.writestr(name, content)
    return data.getvalue()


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


class ForgeTest(unittest.TestCase):
    """A cache that has every file already, so that nothing is fetched: any request is a failure."""

    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.addCleanup(setattr, game, "CACHE", game.CACHE)
        game.CACHE = os.path.join(self.folder.name, "cache")
        self.sources = os.path.join(self.folder.name, "refs", "forge-1.20.1")
        for patch in (mock.patch.object(urllib.request, "urlopen", side_effect=OSError("no network in a test")),
                      mock.patch.object(time, "sleep"),
                      mock.patch.dict(os.environ, {"FFML_REFS": os.path.join(self.folder.name, "refs"),
                                                   "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1"})):
            patch.start()
            self.addCleanup(patch.stop)

    def put(self, path, data):
        target = os.path.join(game.CACHE, path)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "wb") as out:
            out.write(data.encode() if isinstance(data, str) else data)
        return target

    def pin(self, hashes, version, value):
        patch = mock.patch.dict(hashes, {version: value})
        patch.start()
        self.addCleanup(patch.stop)

    def git(self, *command):
        return subprocess.check_output(["git", "-C", self.sources, "-c", "user.name=t", "-c", "user.email=t@example.invalid"]
                                       + list(command)).decode().strip()

    def forge_sources(self):
        """A repository with one patch, at the commit that is pinned."""
        patch = os.path.join(self.sources, "patches", "minecraft", "net", "A.java.patch")
        os.makedirs(os.path.dirname(patch))
        with open(patch, "w") as out:
            out.write("text")
        self.git("init", "-q")
        self.git("add", ".")
        self.git("commit", "-q", "-m", "patches")
        self.pin(inputs.SOURCES, FORGE, self.git("rev-parse", "HEAD"))
        return patch

    def loader(self):
        names = ["org.ow2.asm:asm:9", "net.fabricmc:sponge-mixin:1", "net.fabricmc:fabric-loader:" + LOADER]
        self.put("meta/fabric-1.20.1-%s-profile.json" % LOADER, json.dumps({"libraries": [{"name": n} for n in names]}))
        for name in names:
            self.put("libraries/" + game.maven_path(name), name)
        self.pin(inputs.LOADERS, LOADER, sha1(("net.fabricmc:fabric-loader:" + LOADER).encode()))

    def installation(self, patched=b"patched"):
        """The installer, its installation and Mojang's files, as the caches of a run have them."""
        installer = zipped({"install_profile.json": json.dumps({"data": {"PATCHED_SHA": {"client": "'%s'" % sha1(b"patched")}}})})
        self.put("installers/forge-%s.jar" % FORGE, installer)
        self.pin(names_inputs.INSTALLERS, FORGE, sha1(installer))
        folder = "platform/forge-%s-client/" % FORGE
        ours = folder + "libraries/net/minecraftforge/"
        self.put(folder + ".installed", "")
        for name in ("forge-1.20.1-%s-client.jar", "forge-1.20.1-%s-universal.jar"):
            self.put(ours + "forge/1.20.1-%s/" % FORGE + name % FORGE, patched if "client" in name else b"universal")
        for name in inputs.FORGE_JARS:
            self.put(ours + "%s/1.20.1-%s/%s.jar" % (name, FORGE, name), name)
        for name in inputs.FORGE_PARTS:
            self.put(ours + name + "/1/" + name + ".jar", name)
        self.put(folder + "libraries/net/minecraft/client/1/client-1-srg.jar", "srg")
        self.put(folder + "libraries/a/a.jar", "a")
        self.put(folder + "versions/1.20.1-forge-1/1.20.1-forge-1.json",
                 json.dumps({"libraries": [{"name": "a:a:1", "downloads": {"artifact": {"path": "a/a.jar"}}}]}))
        self.put("libraries/b/b.jar", "b")
        self.put("versions/1.20.1/client.jar", "client")
        self.put("versions/1.20.1/server-classes.jar", "server")
        self.put("meta/vanilla-1.20.1.json", json.dumps({
            "downloads": {"client": {"url": "https://example.invalid/client.jar", "sha1": sha1(b"client")}},
            "libraries": [{"name": "b:b:1", "downloads": {"artifact": {
                "path": "b/b.jar", "url": "https://example.invalid/b.jar", "sha1": sha1(b"b")}}}]}))

    def refused(self, message, call, *arguments):
        with self.assertRaises(game.GameError) as caught:
            call(*arguments)
        self.assertIn(message, str(caught.exception))

    def test_the_lines_of_a_forge_version_are_printed_in_order(self):
        self.installation()
        self.loader()
        self.forge_sources()
        out = io.StringIO()
        with mock.patch.object(sys, "argv", ["inputs.py", "1.20.1"]), contextlib.redirect_stdout(out):
            inputs.main()
        lines = [[os.path.basename(path) for path in line.split(",")] for line in out.getvalue().splitlines()]
        self.assertEqual([["client.jar"], ["server-classes.jar"], ["forge-1.20.1-%s-client.jar" % FORGE],
                          ["forge-1.20.1-%s-universal.jar" % FORGE], ["patches-forge-" + FORGE], ["client-1-srg.jar"],
                          ["asm-9.jar", "fabric-loader-%s.jar" % LOADER],
                          ["%s.jar" % name for name in inputs.FORGE_JARS + inputs.FORGE_PARTS], ["b.jar", "a.jar"]], lines)
        urllib.request.urlopen.assert_not_called()

    def test_a_patched_jar_that_the_installer_does_not_make_is_refused(self):
        self.installation(patched=b"other")
        self.refused("is not what Forge's installer makes", inputs.forge, "1.20.1", FORGE)

    def test_an_installer_that_names_no_patched_hash_is_refused(self):
        self.installation()
        installer = self.put("installers/other.jar", zipped({"install_profile.json": "{}"}))
        folder = os.path.join(game.CACHE, "platform", "forge-%s-client" % FORGE)
        self.refused("doesn't say what it patches", inputs.patched_client, folder, installer, FORGE)

    def test_a_library_that_forge_lacks_is_refused(self):
        self.installation()
        os.remove(os.path.join(game.CACHE, "platform", "forge-%s-client" % FORGE, "libraries", "a", "a.jar"))
        folder = os.path.join(game.CACHE, "platform", "forge-%s-client" % FORGE)
        self.refused("installation lacks", inputs.forge_libraries, folder, "1.20.1")

    def test_a_loader_that_does_not_have_the_pinned_hash_is_not_used(self):
        self.loader()
        self.put("libraries/" + game.maven_path("net.fabricmc:fabric-loader:" + LOADER), "another")
        self.refused("Could not download", inputs.loader_class_path, "1.20.1")
        self.put("meta/fabric-1.20.1-%s-profile.json" % LOADER, json.dumps({"libraries": []}))
        self.refused("names no Loader", inputs.loader_class_path, "1.20.1")

    def test_the_patches_are_those_of_the_pinned_commit(self):
        patch = self.forge_sources()
        folder = inputs.forge_patches(FORGE)
        self.assertTrue(os.path.isfile(os.path.join(folder, "net", "A.java.patch")))
        with open(os.path.join(folder, ".complete")) as done:
            self.assertEqual(inputs.SOURCES[FORGE], done.read())
        with open(patch, "w") as out:
            out.write("changed")
        self.assertEqual(folder, inputs.forge_patches(FORGE), "a copy that is complete is kept")
        os.remove(os.path.join(folder, ".complete"))
        self.refused("are changed", inputs.forge_patches, FORGE)
        self.git("commit", "-q", "-a", "-m", "more")
        self.refused("are not at commit", inputs.forge_patches, FORGE)

    def test_sources_that_are_not_there_or_not_pinned_are_refused(self):
        self.refused("run scripts/refs.sh", inputs.forge_patches, FORGE)
        self.refused("No hash of Forge's sources", inputs.forge_patches, "1")

    def test_every_forge_version_has_its_sources_and_the_loader_its_hash(self):
        with open(os.path.join(game.ROOT, "scripts", "refs.sh")) as script:
            fetched = script.read()
        for minecraft, pins in game.VERSIONS["versions"].items():
            if pins["platform"] == "forge":
                self.assertIn(inputs.SOURCES[pins["platform_version"]], fetched, "scripts/refs.sh fetches another commit")
        self.assertIn(LOADER, inputs.LOADERS)

    def test_a_version_that_is_not_built_is_refused(self):
        with mock.patch.object(sys, "argv", ["inputs.py", "1.0"]):
            self.refused("is not a version", inputs.main)


if __name__ == "__main__":
    unittest.main()
