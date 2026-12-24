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
            files = ["one.jar", "two.jar"]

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
            same = run("same", ["one", "two", "ffmlprobe-1", "fabricated-fml-1", "fabric-api-1", "26.4.1-0.1.0"], ["one:stone", "two:dirt"])
            self.assertEqual([], pack_run.compared(same, theirs, "server", files))
            other = run("swapped", ["one", "two"], ["one:stone", "two:dirt"], ["two", "fabric_api", "one"])
            self.assertEqual(["the order of the mods: two where the platform has one"], pack_run.compared(other, theirs, "server", files))
            self.assertEqual(["lacks blocks: two:dirt"], pack_run.compared(run("less", ["one", "two"], ["one:stone"]), theirs, "server", files))
            self.assertIn("no run of the same mods", pack_run.compared(run("other", ["one"], ["one:stone"]), theirs, "server", ["one.jar"])[0])
            self.assertEqual(["the probe wrote nothing"], pack_run.compared(same, theirs, "client", files))

    def test_what_changes_from_launch_to_launch_on_the_platform_is_not_compared(self):
        def probe(*lenses):
            return {"creative_tabs": {"mod:tab": ["mod:lens" + lens for lens in lenses] + ["mod:door=1"]}, "blocks": ["mod:door"]}
        first, second = probe(" {dye:1}=1", " {dye:2}=1"), probe(" {dye:3}=1", " {dye:2}=1")

        def left(ours, again=second):
            return pack_run.steady(pack_run.corpus_run.differences(first, ours), pack_run.corpus_run.differences(first, again))
        self.assertEqual([], left(probe(" {dye:4}=1", " {dye:5}=1")))
        self.assertEqual([("lacks", ("creative_tabs", "mod:tab"), ["mod:lens {dye:1}=1"])], left(probe(" {dye:2}=1")))
        self.assertEqual([("lacks", ("blocks",), ["mod:door"])], left(dict(second, blocks=[])))
        self.assertEqual(2, len(left(probe(" {dye:4}=1", " {dye:2}=1"), again=first)))

    def test_each_launch_keeps_what_its_probe_wrote(self):
        with tempfile.TemporaryDirectory() as folder:
            for number in (1, 2):
                with open(os.path.join(folder, "probe.json"), "w") as f:
                    json.dump({"side": "server", "blocks": [str(number)]}, f)
                pack_run.corpus_run.keep_probe(folder, number)
            self.assertEqual([["1"], ["2"], None], [found and found["blocks"] for found in (
                pack_run.corpus_run.probe_of(folder, "server", number) for number in (1, 2, 3))])
            os.remove(os.path.join(folder, "probe.json"))
            pack_run.corpus_run.keep_probe(folder, 3)
            self.assertIsNone(pack_run.corpus_run.probe_of(folder, "server", 3))


if __name__ == "__main__":
    unittest.main()
