import hashlib
import io
import json
import os
import sys
import tempfile
import time
import unittest
import urllib.request
import zipfile
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import game  # noqa: E402
import names_inputs  # noqa: E402

CONFIG = "de/oceanlabs/mcp/mcp_config/1/mcp_config-1.zip"


def zipped(files):
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w") as jar:
        for name, content in files.items():
            jar.writestr(name, content)
    return data.getvalue()


def sha1(data):
    return hashlib.sha1(data).hexdigest()


class NamesInputsTest(unittest.TestCase):
    """A cache that has every file already, so that nothing is fetched: any request is a failure."""

    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.addCleanup(setattr, game, "CACHE", game.CACHE)
        game.CACHE = os.path.join(self.folder.name, "cache")
        for patch in (mock.patch.object(urllib.request, "urlopen", side_effect=OSError("no network in a test")),
                      mock.patch.object(time, "sleep")):
            patch.start()
            self.addCleanup(patch.stop)

    def put(self, path, data):
        target = os.path.join(game.CACHE, path)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "wb") as out:
            out.write(data)
        return target

    def profile(self, config, **artifact):
        entry = {"url": names_inputs.FORGE_MAVEN + CONFIG, "path": CONFIG, "sha1": sha1(config)}
        entry.update(artifact)
        library = {"name": "de.oceanlabs.mcp:mcp_config:1@zip", "downloads": {"artifact": entry}}
        return zipped({"install_profile.json": json.dumps({"libraries": [library]})})

    def cache(self, config=None, installer=None, **artifact):
        """Fills the cache for 1.20.1 and pins the hashes of what was put there."""
        config = zipped({"config/joined.tsrg": "tsrg2 obf srg id\n"}) if config is None else config
        installer = self.profile(config, **artifact) if installer is None else installer
        forge = game.VERSIONS["versions"]["1.20.1"]["platform_version"]
        self.put("libraries/" + CONFIG, config)
        self.put("installers/forge-%s.jar" % forge, installer)
        client, mappings, intermediary = b"client", b"mappings", b"intermediary"
        self.put("versions/1.20.1/server-classes.jar", b"server classes")
        self.put("versions/1.20.1/client.jar", client)
        self.put("versions/1.20.1/client-mappings.txt", mappings)
        self.put("libraries/net/fabricmc/intermediary/1.20.1/intermediary-1.20.1.jar", intermediary)
        self.put("meta/vanilla-1.20.1.json", json.dumps({"downloads": {
            "client": {"url": "https://example.invalid/client.jar", "sha1": sha1(client)},
            "client_mappings": {"url": "https://example.invalid/client.txt", "sha1": sha1(mappings)}}}).encode())
        for hashes, version, data in ((names_inputs.INSTALLERS, forge, installer),
                                      (names_inputs.INTERMEDIARY, "1.20.1", intermediary)):
            patch = mock.patch.dict(hashes, {version: sha1(data)})
            patch.start()
            self.addCleanup(patch.stop)

    def refused(self, message, minecraft="1.20.1"):
        with self.assertRaises(game.GameError) as caught:
            names_inputs.inputs(minecraft)
        self.assertIn(message, str(caught.exception))

    def test_the_five_inputs_are_printed_in_the_order_of_the_options(self):
        self.cache()
        paths = names_inputs.inputs("1.20.1")
        self.assertEqual(["joined.tsrg", "client-mappings.txt", "intermediary-1.20.1.jar", "client.jar", "server-classes.jar"],
                         [os.path.basename(p) for p in paths])
        with open(paths[0]) as tsrg:
            self.assertEqual("tsrg2 obf srg id\n", tsrg.read())
        urllib.request.urlopen.assert_not_called()

    def test_every_version_of_versions_json_that_is_forge_has_its_hashes(self):
        for minecraft, pins in game.VERSIONS["versions"].items():
            if pins["platform"] == "forge":
                self.assertIn(pins["platform_version"], names_inputs.INSTALLERS)
                self.assertIn(minecraft, names_inputs.INTERMEDIARY)

    def test_a_file_that_does_not_have_the_pinned_hash_is_not_used(self):
        self.cache()
        self.put("libraries/net/fabricmc/intermediary/1.20.1/intermediary-1.20.1.jar", b"another")
        self.refused("Could not download")

    def test_a_version_without_a_pinned_hash_is_refused(self):
        self.cache()
        with mock.patch.dict(names_inputs.INSTALLERS, clear=True):
            self.refused("No hash of Forge's installer")

    def test_a_version_that_is_not_forges_is_refused(self):
        self.refused("is not a Forge version", "26.3")
        self.refused("is not a Forge version", "1.0")

    def test_an_installer_that_names_no_mcp_config_is_refused(self):
        for installer in (zipped({"install_profile.json": '{"libraries": []}'}), zipped({"other": ""}), b"no zip",
                          zipped({"install_profile.json": "not json"})):
            self.cache(installer=installer)
            self.refused("doesn't say where one MCPConfig is")

    def test_an_mcp_config_from_elsewhere_or_out_of_the_cache_is_refused(self):
        for artifact in ({"url": "https://example.invalid/mcp_config.zip"}, {"path": "../../evil.zip"}):
            self.cache(**artifact)
            self.refused("unexpected place")
        self.assertFalse(os.path.exists(os.path.join(self.folder.name, "evil.zip")))

    def test_an_mcp_config_without_names_is_refused(self):
        self.cache(config=zipped({"config.json": "{}"}))
        self.refused("no config/joined.tsrg")


if __name__ == "__main__":
    unittest.main()
