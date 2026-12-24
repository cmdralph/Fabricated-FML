import json
import os
import tempfile
import unittest
from unittest import mock

import pack_run


def item(slug, *needs):
    return {"slug": slug, "project": slug.upper(), "file": slug + ".jar", "dependencies": list(needs)}


class PackRunTest(unittest.TestCase):
    def test_what_works_on_both_sides_comes_with_what_it_needs(self):
        results = {"one": {"server": {"result": "passed"}, "client": {"result": "unchecked"}},
                   "two": {"server": {"result": "passed"}, "client": {"result": "failed"}},
                   "three": {"server": {"result": "passed"}},
                   "four": {"server": {"result": "passed"}, "client": {"result": "passed"}}}
        pinned = [item("two"), item("one", "LIB"), item("three"), item("four", "LIB"), item("five"), item("lib")]
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(pack_run.corpus_run, "RESULTS", folder):
            with open(os.path.join(folder, "26.3.json"), "w") as f:
                json.dump(results, f)
            self.assertEqual(["four", "lib", "one"], [e["slug"] for e in pack_run.working("26.3", pinned)])
            self.assertEqual(["lib", "one"], [e["slug"] for e in pack_run.working("26.3", pinned, ["four"])])

    def test_our_line_tells_what_a_launch_cost(self):
        line = "[12:00:00] [main/INFO]: 41 of 43 NeoForge mods loaded in 250 ms (2 translated, 39 from the cache). Details: logs/x.txt"
        self.assertEqual({"loaded": 41, "found": 43, "ms": 250, "translated": 2, "cached": 39}, pack_run.took(["Loading", line]))
        self.assertIsNone(pack_run.took(["Loading 40 mods"]))

    def test_a_jar_is_off_with_its_reason_or_not_named_at_all(self):
        lines = ["[PASSED] one 1.0 (one.jar)", "[DISABLED] two 1.0 (two.jar): two can't be used with one 1.0"]
        with mock.patch.object(pack_run.corpus_run, "for_fabric", lambda jar: jar.endswith("both.jar")), \
                mock.patch.object(pack_run.corpus, "mod_path", lambda entry, cache: entry["file"]):
            self.assertEqual(({"two.jar": "two can't be used with one 1.0"}, ["lost.jar"]),
                             pack_run.off(lines, [item("one"), item("two"), item("both"), item("lost")]))

    def test_a_pack_is_compared_with_one_of_the_same_mods_only(self):
        with tempfile.TemporaryDirectory() as folder:
            def run(name, mods, blocks, order=None):
                os.makedirs(os.path.join(folder, name, "mods"))
                for mod in mods:
                    open(os.path.join(folder, name, "mods", mod + ".jar"), "w").close()
                with open(os.path.join(folder, name, "probe.json"), "w") as f:
                    json.dump({"side": "server", "blocks": blocks}, f)
                with open(os.path.join(folder, name, "out-1.txt"), "w") as f:
                    f.write("[04:07:41] [modloading-worker-8/INFO]: PROBE order: %s\n" % " ".join(order or mods))
                return os.path.join(folder, name)

            theirs = run("theirs", ["one", "two", "ffmlprobe-1"], ["one:stone", "two:dirt"])
            same = run("same", ["one", "two", "ffmlprobe-1", "fabricated-fml-1", "fabric-api-1"], ["one:stone", "two:dirt"])
            self.assertEqual([], pack_run.compared(same, theirs, "server"))
            other = run("swapped", ["one", "two"], ["one:stone", "two:dirt"], ["two", "fabric_api", "one"])
            self.assertEqual(["the order of the mods: two where the platform has one"], pack_run.compared(other, theirs, "server"))
            self.assertEqual(["lacks blocks: two:dirt"], pack_run.compared(run("less", ["one", "two"], ["one:stone"]), theirs, "server"))
            self.assertIn("no run of the same mods", pack_run.compared(run("other", ["one"], ["one:stone"]), theirs, "server")[0])
            self.assertEqual(["the probe wrote nothing"], pack_run.compared(same, theirs, "client"))


if __name__ == "__main__":
    unittest.main()
