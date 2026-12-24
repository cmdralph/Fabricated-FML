import argparse
import json
import os
import re
import sys
import tempfile
import unittest
import zipfile
from unittest import mock

import check_log
import corpus_run

ITEM = {"slug": "one", "project": "P1", "version": "V1", "file": "one (new)-1.0.jar", "dependencies": ["P2"], "version_number": "1.0"}
LIBRARY = {"slug": "two", "project": "P2", "file": "two.jar", "dependencies": ["P1", "P3", "gone"]}
SMALL = {"slug": "three", "project": "P3", "file": "three.jar", "dependencies": []}
SERVER = {"run": "corpus/one-server", "side": "server", "on": "fabric"}
CHECK = {"id": "one-block", "file": "out", "pattern": "Changed the block"}


class CorpusRunTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name

    def write(self, name, text):
        with open(os.path.join(self.folder, name), "w") as f:
            f.write(text)

    def fine(self, report="[LOADED] one 1.0 (one (new)-1.0.jar)"):
        self.write("out-1.txt", "Done (1.2s)! For help\nChanged the block at 0, 0, 0\n")
        self.write("status-1.txt", "exit 0\n")
        self.write("report-1.txt", report + "\n")

    def outcome(self, rows=(CHECK,), **run):
        return corpus_run.outcome("26.3", ITEM, dict(SERVER, **run), self.folder, list(rows))

    def test_a_mod_gets_all_it_needs_once(self):
        self.assertEqual(["one", "two", "three"], [e["slug"] for e in corpus_run.needed(ITEM, [ITEM, LIBRARY, SMALL])])

    def test_passed_needs_a_check(self):
        self.fine()
        self.assertEqual({"result": "passed", "checks": ["one-block"]}, self.outcome())
        self.assertEqual({"result": "unchecked"}, self.outcome([]))

    def test_a_check_that_finds_nothing_fails(self):
        self.fine()
        self.assertEqual({"result": "failed", "why": "one-block"}, self.outcome([dict(CHECK, pattern="never there")]))

    def test_a_mod_that_is_off_has_its_reason(self):
        self.fine("[DISABLED] one 1.0 (one (new)-1.0.jar): it adds values to enums (yet): no")
        self.assertEqual({"result": "disabled", "why": "it adds values to enums (yet): no"}, self.outcome())
        self.fine("[LOADED] one 1.0 (one (new)-1.0.jar)\n[DISABLED] more 1.0 (one (new)-1.0.jar): why")
        self.assertEqual({"result": "disabled", "why": "why"}, self.outcome())
        self.fine("[LOADED] one 1.0 (one (new)-1.0.jar)\n[DISABLED] two 1.0 (two.jar): broken")
        self.assertEqual("passed", self.outcome()["result"])

    def test_a_mod_nobody_speaks_of_fails(self):
        self.fine("[LOADED] two 1.0 (two.jar)")
        self.assertEqual({"result": "failed", "why": "the report doesn't name it"}, self.outcome())
        self.assertEqual("passed", self.outcome(on="platform")["result"])

    def test_checks_that_only_show_a_mod_loading_leave_it_unchecked(self):
        self.fine()
        weak = dict(CHECK, id="one-config", proves="load")
        self.assertEqual({"result": "unchecked", "checks": ["one-config"], "why": "its checks show no more than that it loads"},
                         self.outcome([weak]))
        self.assertEqual({"result": "passed", "checks": ["one-block", "one-config"]}, self.outcome([CHECK, weak]))
        # Such a check still has to hold.
        self.assertEqual({"result": "failed", "why": "one-config"}, self.outcome([dict(weak, pattern="never there")]))

    def test_a_side_the_mod_does_nothing_on_passes_without_a_check(self):
        self.fine()
        item = dict(ITEM, server_side="unsupported", client_side="required")
        self.assertEqual({"result": "passed", "nothing_to_see": "Modrinth lists the mod as unsupported on the server"},
                         corpus_run.outcome("26.3", item, SERVER, self.folder, []))
        self.assertEqual({"result": "passed", "checks": ["one-block"]},
                         corpus_run.outcome("26.3", item, SERVER, self.folder, [CHECK]))
        for side in ("required", "optional", "unknown"):
            self.assertEqual({"result": "unchecked"},
                             corpus_run.outcome("26.3", dict(item, server_side=side), SERVER, self.folder, []))

    def test_a_side_the_mod_does_nothing_on_still_fails_and_still_is_off(self):
        item = dict(ITEM, server_side="unsupported")

        def outcome():
            return corpus_run.outcome("26.3", item, SERVER, self.folder, [])

        self.fine()
        self.write("out-1.txt", "Done (1.2s)! For help\nException in server tick loop\n")
        self.assertEqual({"result": "failed", "why": "no-exception"}, outcome())
        self.fine()
        os.makedirs(os.path.join(self.folder, "crash-reports"))
        self.write(os.path.join("crash-reports", "crash.txt"), "---- Minecraft Crash Report ----\n")
        self.assertEqual({"result": "failed", "why": "no-crash"}, outcome())
        os.remove(os.path.join(self.folder, "crash-reports", "crash.txt"))
        self.fine("[LOADED] two 1.0 (two.jar)")
        self.assertEqual({"result": "failed", "why": "the report doesn't name it"}, outcome())
        self.fine("[DISABLED] one 1.0 (one (new)-1.0.jar): why")
        self.assertEqual({"result": "disabled", "why": "why"}, outcome())

    def test_a_jar_that_only_holds_mods_and_languages_is_named_by_them(self):
        self.fine("[LOADED] inner 1.0 (one (new)-1.0.jar > inner.jar)")
        self.assertEqual("passed", self.outcome()["result"])
        self.fine("[DISABLED] inner 1.0 (one (new)-1.0.jar > inner.jar): why")
        self.assertEqual({"result": "disabled", "why": "why"}, self.outcome())
        # What a mod brings along says nothing about the mod.
        self.fine("[LOADED] one 1.0 (one (new)-1.0.jar)\n[DISABLED] inner 1.0 (one (new)-1.0.jar > inner.jar): why")
        self.assertEqual("passed", self.outcome()["result"])
        for place in ("one (new)-1.0.jar", "one (new)-1.0.jar > lang.jar"):
            self.fine("Mod language: one 1.0 (%s)" % place)
            self.assertEqual("passed", self.outcome()["result"])
        self.fine("Mod language: two 1.0 (two.jar)")
        self.assertEqual("failed", self.outcome()["result"])

    def test_a_jar_that_fabric_loader_runs_is_not_ours(self):
        jar = os.path.join(self.folder, "both.jar")
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("fabric.mod.json", "{}")
        self.fine("[LOADED] two 1.0 (two.jar)")
        # Not even when it keeps Fabric Loader from starting.
        for status in ("exit 0\n", "exit 1\n"):
            self.write("status-1.txt", status)
            with mock.patch.object(corpus_run.corpus, "mod_path", lambda *_: jar):
                self.assertEqual("fabric", self.outcome()["result"])
                self.assertNotEqual("fabric", self.outcome(on="platform")["result"])
        self.assertEqual("failed", self.outcome()["result"])

    def test_a_world_kept_closed_for_a_mod_that_is_off_is_no_failure(self):
        client = {"side": "client", "run": "corpus/one-client"}
        asked = 'HARNESS screen io.github.cmdralph.fabricatedfml.guard.MissingModsScreen "Open this world without its mods?"\n'
        self.fine("[DISABLED] one 1.0 (one (new)-1.0.jar): why")
        self.write("out-1.txt", asked)
        self.assertEqual({"result": "disabled", "why": "why"}, self.outcome(**client))
        self.write("status-1.txt", "exit 1\n")
        self.assertEqual("failed", self.outcome(**client)["result"])
        self.write("status-1.txt", "exit 0\n")
        self.write("out-1.txt", "no question\n")
        self.assertEqual("failed", self.outcome(**client)["result"])
        self.fine()
        self.write("out-1.txt", asked)
        self.assertEqual("failed", self.outcome(**client)["result"])

    def test_a_game_that_ends_badly_fails_even_with_the_mod_off(self):
        self.fine("[DISABLED] one 1.0 (one (new)-1.0.jar): why")
        self.write("status-1.txt", "exit 1\n")
        self.assertEqual({"result": "failed", "why": "stopped"}, self.outcome())

    def test_a_crash_report_fails(self):
        self.fine()
        os.mkdir(os.path.join(self.folder, "crash-reports"))
        self.write("crash-reports/crash.txt", "---- Minecraft Crash Report ----\n")
        self.assertEqual({"result": "failed", "why": "no-crash"}, self.outcome())

    def test_the_general_checks_exist(self):
        self.assertEqual(set(corpus_run.GENERAL), {r["id"] for r in check_log.table("checks.tsv")} & set(corpus_run.GENERAL))

    def test_checks_are_chosen_by_mod_version_and_side(self):
        rows = [dict(CHECK, mod="one", versions="*", side="server"), dict(CHECK, mod="one", versions="26.2", side="server"),
                dict(CHECK, mod="one", versions="*", side="client"), dict(CHECK, mod="two", versions="*", side="server")]
        self.assertEqual(rows[:1], corpus_run.checks_of(rows, "one", "26.3", "server"))

    def test_results_are_kept_beside_one_another(self):
        with mock.patch.object(corpus_run, "RESULTS", os.path.join(self.folder, "results")):
            corpus_run.store("26.3", "fabric", "one", {"server": {"result": "passed"}})
            corpus_run.store("26.3", "fabric", "two", {"server": {"result": "failed"}})
            corpus_run.store("26.3", "platform", "one", {"server": {"result": "unchecked"}})
        with open(os.path.join(self.folder, "results", "26.3.json")) as f:
            self.assertEqual({"one", "two"}, set(json.load(f)))
        self.assertTrue(os.path.isfile(os.path.join(self.folder, "results", "26.3-platform.json")))

    def test_a_run_has_the_mod_with_its_needs_and_the_commands(self):
        options = argparse.Namespace(on="fabric", probe=False)
        jars = os.path.join(self.folder, "cache")
        for entry in (ITEM, LIBRARY, SMALL):
            os.makedirs(os.path.join(jars, entry["slug"]))
            self.write("cache/%s/%s" % (entry["slug"], entry["file"]), entry["slug"])
        seen = {}

        def prepare(directory, minecraft, run, _):
            os.makedirs(os.path.join(directory, "mods"))
            seen.update(run)

        with mock.patch.object(corpus_run.game, "ROOT", self.folder), \
                mock.patch.object(corpus_run.corpus, "mod_path", lambda e, _: os.path.join(jars, e["slug"], e["file"])), \
                mock.patch.multiple(corpus_run.smoke, prepare=prepare, command=lambda *_: [], launch=lambda *_: None):
            rows = [dict(CHECK, commands="say a ; say b"), dict(CHECK, commands=""), dict(CHECK, commands="say c")]
            corpus_run.run_side("26.3", ITEM, [ITEM, LIBRARY, SMALL], "client", rows, options)
        self.assertEqual("say a ; say b ; say c", seen["commands"])
        self.assertEqual("corpus/one-server", seen["world"])
        folder = os.path.join(self.folder, "run", "26.3", "corpus", "one-client", "mods")
        self.assertEqual(sorted(e["file"] for e in (ITEM, LIBRARY, SMALL)), sorted(os.listdir(folder)))

    def test_a_client_gets_the_world_its_server_made(self):
        os.makedirs(os.path.join(self.folder, "run", "26.3", "corpus", "one-platform-server", "world"))
        self.write("run/26.3/corpus/one-platform-server/world/level.dat", "made")
        with mock.patch.object(corpus_run.game, "ROOT", self.folder), mock.patch.object(corpus_run, "needed", lambda *_: []), \
                mock.patch.multiple(corpus_run.smoke, command=lambda *_: [], launch=lambda *_: None):
            corpus_run.run_side("26.3", ITEM, [], "client", [], argparse.Namespace(on="platform", probe=False))
        self.assertTrue(os.path.isfile(os.path.join(self.folder, "run", "26.3", "corpus", "one-platform-client", "saves", "world", "level.dat")))


TOML = """modLoader="javafml"
[[mods]]  # the first
modId="one"
displayName="One"
[[mods]]
    modId = 'one_extra'
[[dependencies.one]]
modId="neoforge"
"""


def server(**content):
    return dict({"side": "server", "commands": ["help"], "tried": {"blocks": 1}}, **content)


BLOCKS = {"minecraft:block": ["one:a", "one:b"]}


class ProbeContentTest(unittest.TestCase):
    def test_a_jar_names_the_mods_it_declares(self):
        with tempfile.TemporaryDirectory() as folder:
            jar = os.path.join(folder, "mod.jar")
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr("META-INF/neoforge.mods.toml", TOML)
            self.assertEqual({"one", "one_extra"}, corpus_run.namespaces(jar))
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr("fabric.mod.json", "{}")
            self.assertEqual(set(), corpus_run.namespaces(jar))
            with open(jar, "w") as f:
                f.write("no zip")
            self.assertEqual(set(), corpus_run.namespaces(jar))
            self.assertEqual(set(), corpus_run.namespaces(os.path.join(folder, "gone.jar")))

    def test_a_jar_names_its_mods_to_forge_too(self):
        with tempfile.TemporaryDirectory() as folder:
            jar = os.path.join(folder, "mod.jar")
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr("META-INF/mods.toml", TOML)
            self.assertEqual({"one", "one_extra"}, corpus_run.namespaces(jar))

    def test_only_what_is_named_after_the_mod_is_its_content(self):
        for found in ({"registries": BLOCKS}, {"recipes": {"minecraft:smelting": ["one:ore"]}},
                      {"tags": {"minecraft:block #one:ores": []}}, {"tags": {"minecraft:block #minecraft:logs": ["one:log"]}},
                      {"configs": {"one-common.toml": {}}}, {"key_mappings": {"key.one.open": "minecraft:misc"}},
                      {"creative_tabs": {"minecraft:ingredients": {"one:a": 1}}}):
            self.assertTrue(corpus_run.has_content(server(**found), {"one"}), found)
        for found in ({}, {"registries": {"minecraft:block": ["library:a", "someone:a", "one_extra:a"]}},
                      {"configs": {"someone-common.toml": {"one": "true"}}}, {"missing_item_models": ["one:a"]},
                      {"errors": {"x": "one:a"}}, {"commands": ["one:go"]}):
            self.assertFalse(corpus_run.has_content(server(**found), {"one"}), found)
        self.assertFalse(corpus_run.has_content(server(registries=BLOCKS), set()))

    def test_equal_findings_have_no_differences(self):
        found = server(registries=BLOCKS, attributes={"one:pig": {"minecraft:max_health": "10.0"}})
        self.assertEqual([], corpus_run.differences(found, json.loads(json.dumps(found))))

    def test_differences_name_what_is_lacking_extra_and_wrong(self):
        platform = server(registries=BLOCKS, tried={"blocks": 2}, items={"one:a": {"used_on_a_block": "Success"}})
        ours = server(registries={"minecraft:block": ["one:a", "one:c"]}, tried={"blocks": 1},
                      items={"one:a": {"used_on_a_block": "Success"}, "one:c": {"codec": "error: x"}})
        lines = corpus_run.described(corpus_run.differences(platform, ours))
        self.assertEqual(['extra items: one:c={"codec":"error: x"}', "lacks registries minecraft:block: one:b",
                          "differs tried blocks: 2 -> 1", "extra registries minecraft:block: one:c"], lines)

    def test_the_order_of_a_list_in_a_config_is_no_difference(self):
        def differing(one, other):
            return corpus_run.differences(server(configs={"one-server.toml": {"most": one}}), server(configs={"one-server.toml": {"most": other}}))
        self.assertEqual([], differing("[chest|1, barrel|2]", "[barrel|2, chest|1]"))
        self.assertEqual(1, len(differing("[chest|1, barrel|2]", "[barrel|1, chest|1]")))
        self.assertEqual(1, len(differing("[chest, chest]", "[chest]")))
        self.assertEqual(1, len(differing("ab, c", "c, ab")))

    def test_a_part_that_is_absent_is_named_with_what_is_in_it(self):
        platform = server(registries=BLOCKS, advancements=["one:x", "one:x", "one:y"], data_maps={"m": {"one:a": "1"}})
        lines = corpus_run.described(corpus_run.differences(platform, server()))
        self.assertEqual(["lacks advancements: one:x, one:x, one:y", "lacks data_maps: m={\"one:a\":\"1\"}",
                          "lacks registries minecraft:block: one:a, one:b"], lines)
        # An empty registry of a mod's own is content too.
        self.assertEqual([("lacks", ("registries",), ["one:kinds"])],
                         corpus_run.differences(server(registries={"one:kinds": []}), server(registries={})))

    def test_more_missing_models_and_errors_come_first(self):
        platform = server(missing_item_models=["one:old"], registries=BLOCKS)
        ours = server(missing_item_models=["one:new"], registries=BLOCKS, errors={"recipes": "error: y"},
                      commands=["help", "odd"])
        self.assertEqual(["extra errors: recipes=error: y", "extra missing_item_models: one:new", "extra commands: odd",
                          "lacks missing_item_models: one:old"],
                         corpus_run.described(corpus_run.differences(platform, ours)))

    def test_a_long_list_of_differences_is_cut(self):
        platform = {str(i): "a" for i in range(20)}
        lines = corpus_run.described(corpus_run.differences(platform, dict.fromkeys(platform, "b")))
        self.assertEqual((13, "and 8 more differences"), (len(lines), lines[-1]))
        many = corpus_run.described(corpus_run.differences(["one:%d" % i for i in range(9)], []))
        self.assertEqual(["lacks sections: one:0, one:1, one:2 (+6 more)"], many)


class ProbeRunTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        for target, name, value in ((corpus_run, "PROBES", os.path.join(self.folder, "probe")),
                                    (corpus_run, "namespaces", lambda _: {"one"}),
                                    (corpus_run.corpus, "mod_path", lambda *_: __file__)):
            patch = mock.patch.object(target, name, value)
            patch.start()
            self.addCleanup(patch.stop)

    def probed(self, on, found, side="server", result=None, item=ITEM):
        path = os.path.join(self.folder, "probe.json")
        if os.path.exists(path):
            os.remove(path)
        if found is not None:
            with open(path, "w") as f:
                f.write(found if isinstance(found, str) else json.dumps(found))
        return corpus_run.probed("26.3", item, {"on": on, "side": side}, self.folder, result or {"result": "unchecked"})

    def test_ours_passes_when_it_finds_what_the_platform_found(self):
        found = server(registries=BLOCKS)
        self.assertEqual({"result": "passed", "checks": ["probe"]}, self.probed("platform", found))
        self.assertEqual({"result": "passed", "checks": ["probe"]}, self.probed("fabric", found))
        self.assertEqual({"result": "passed", "checks": ["one-block", "probe"]},
                         self.probed("fabric", found, result={"result": "passed", "checks": ["one-block"]}))
        with open(corpus_run.reference_path("26.3", "one")) as f:
            text = f.read()
        self.assertEqual({"version": "1.0", "server": found}, json.loads(text))
        self.assertEqual(1, text.count("\n"))

    def test_ours_fails_with_the_differences(self):
        self.probed("platform", server(registries=BLOCKS))
        result = self.probed("fabric", server())
        self.assertEqual("failed", result["result"])
        self.assertEqual(["lacks registries minecraft:block: one:a, one:b"], result["differences"])
        self.assertEqual("probe: " + result["differences"][0], result["why"])

    def test_a_mod_that_adds_nothing_stays_as_it_was(self):
        found = server(registries={"minecraft:block": ["library:a"]})
        self.assertEqual({"result": "unchecked"}, self.probed("platform", found))
        self.assertEqual({"result": "unchecked"}, self.probed("fabric", found))

    def test_a_client_counts_with_what_the_server_showed(self):
        self.probed("platform", server(registries=BLOCKS))
        self.probed("platform", {"side": "client"}, side="client")
        self.assertEqual("passed", self.probed("fabric", {"side": "client"}, side="client")["result"])
        self.assertEqual({"server", "client"}, set(corpus_run.references("26.3", ITEM)))

    def test_no_whole_probe_of_this_side_fails(self):
        for found in (None, "{\"side\": \"ser", {"side": "client"}, "[]"):
            self.assertEqual({"result": "failed", "why": "probe: no probe.json"}, self.probed("fabric", found))

    def test_nothing_to_compare_with_is_said(self):
        why = "probe: no run of the platform to compare with"
        self.assertEqual({"result": "unchecked", "why": why}, self.probed("fabric", server()))
        self.probed("platform", server(registries=BLOCKS))
        newer = dict(ITEM, version_number="2.0")
        self.assertEqual({"result": "unchecked", "why": why}, self.probed("fabric", server(), item=newer))

    def test_a_run_that_failed_is_left_as_it_is_and_kept_nowhere(self):
        for on in ("fabric", "platform"):
            for result in ({"result": "failed", "why": "stopped"}, {"result": "disabled", "why": "no"}):
                self.assertEqual(result, self.probed(on, server(), result=result))
        self.assertFalse(os.path.exists(corpus_run.reference_path("26.3", "one")))

    def run_side(self, on, side, minecraft="26.3"):
        seen = {}

        def prepare(directory, minecraft, run, _):
            os.makedirs(os.path.join(directory, "mods"), exist_ok=True)
            seen.update(run, directory=directory)

        with mock.patch.object(corpus_run.game, "ROOT", self.folder), \
                mock.patch.multiple(corpus_run.smoke, prepare=prepare, command=lambda *_: [], launch=lambda *_: None):
            corpus_run.run_side(minecraft, dict(ITEM, dependencies=[]), [], side, [dict(CHECK, commands="say a")],
                                argparse.Namespace(on=on, probe=True))
        return seen

    def test_a_run_with_the_probe_waits_for_it(self):
        ours = self.run_side("fabric", "server")
        self.assertEqual("wait PROBE done ; say a", ours["commands"])
        self.assertEqual(corpus_run.OURS + " " + corpus_run.PROBE_MOD, ours["mods"])
        with open(os.path.join(ours["directory"], "server.properties")) as f:
            self.assertIn("pause-when-empty-seconds=0\n", f.read())
        platform = self.run_side("platform", "server")
        self.assertEqual(corpus_run.PROBE_MOD, platform["mods"])
        client = self.run_side("platform", "client")
        self.assertEqual((corpus_run.PROBE_MOD, "PROBE done"), (client["mods"], client["until"]))
        ours = self.run_side("fabric", "client")
        self.assertEqual((corpus_run.OURS + " harness " + corpus_run.PROBE_MOD, ""), (ours["mods"], ours["until"]))

    def test_a_forge_version_runs_the_jar_of_forges_module(self):
        seen = self.run_side("fabric", "server", minecraft="1.20.1")
        self.assertEqual("file:forge/{mc}/build/libs/*.jar fabric-api " + corpus_run.PROBE_MOD, seen["mods"])

    def test_the_platforms_client_goes_without_the_harness(self):
        for name, text in (("out-1.txt", "PROBE done\n"), ("status-1.txt", "exit 0\n")):
            with open(os.path.join(self.folder, name), "w") as f:
                f.write(text)
        run = {"run": "corpus/one-platform-client", "side": "client", "on": "platform"}
        self.assertEqual({"result": "unchecked"}, corpus_run.outcome("26.3", ITEM, run, self.folder, []))
        result = corpus_run.outcome("26.3", ITEM, dict(run, on="fabric"), self.folder, [])
        self.assertEqual("joined, stayed, drawn", result["why"])

    def main(self, arguments, mods=(ITEM,), rows=()):
        """The mods and sides a command line runs."""
        ran = []
        with mock.patch.object(sys, "argv", ["corpus_run.py", "26.3"] + list(arguments)), \
                mock.patch.object(corpus_run.corpus, "PINS", self.folder), \
                mock.patch.object(corpus_run.corpus, "pins", lambda _: list(mods)), \
                mock.patch.object(corpus_run.check_log, "table", lambda _: list(rows)), \
                mock.patch.object(corpus_run, "run_side",
                                  lambda *a: ran.append((a[1]["slug"], a[3])) or {"result": "unchecked"}), \
                mock.patch.object(corpus_run, "store", lambda *_: None), mock.patch("builtins.print"), \
                mock.patch("sys.stderr"):
            with open(os.path.join(self.folder, "26.3.json"), "w") as f:
                json.dump({"mods": list(mods)}, f)
            corpus_run.main()
        return ran

    def sides(self, *arguments):
        return [side for _, side in self.main(arguments)]

    def test_the_parts_share_the_mods_evenly_and_in_their_order(self):
        mods = [dict(ITEM, slug="mod%d" % n) for n in range(7)]

        def slugs(*arguments):
            return [slug for slug, side in self.main(arguments, mods) if side == "server"]

        parts = [slugs("--part", "%d/3" % n) for n in (1, 2, 3)]
        self.assertEqual([["mod0", "mod3", "mod6"], ["mod1", "mod4"], ["mod2", "mod5"]], parts)
        self.assertEqual(slugs(), slugs("--part", "1/1"))
        self.assertEqual(["mod4"], slugs("mod1", "mod4", "mod5", "--part", "2/2"), "the parts are of the mods asked for")

    def test_a_part_that_there_is_none_of_is_refused(self):
        for text in ("0/2", "3/2", "1", "1/0", "a/b", "1/2/3"):
            with self.assertRaises(SystemExit, msg=text):
                self.main(["--part", text])

    def test_a_word_for_what_a_check_proves_that_means_nothing_stops_the_run(self):
        row = dict(CHECK, mod="one", versions="26.3", side="server", proves="lod")
        with self.assertRaises(SystemExit):
            self.main([], rows=[row])
        self.assertEqual([("one", "server"), ("one", "client")], self.main([], rows=[dict(row, proves="load")]))

    def test_the_checks_of_forge_are_of_its_pinned_mods(self):
        pinned = {item["slug"] for item in corpus_run.corpus.pins("1.20.1")}
        rows = [row for row in check_log.table("corpus-checks.tsv") if check_log.names(row["versions"], "1.20.1")]
        self.assertTrue(rows)
        self.assertEqual(set(), {row["mod"] for row in rows} - pinned)
        for row in rows:
            self.assertIn(row["proves"], ("", "load"), row["id"])

    def test_a_need_nothing_can_give_stops_the_run_before_any_game(self):
        with self.assertRaises(SystemExit):
            self.main([], rows=[dict(CHECK, mod="one", versions="26.3", side="client", needs="lok=title")])

    def needing(self, needs, side="client", on="fabric", probe=False, jar=None):
        """A run of a side whose check needs something: what it was made with, and what its game was started with."""
        seen = {}

        def prepare(directory, minecraft, run, _):
            os.makedirs(os.path.join(directory, "mods"), exist_ok=True)
            with open(os.path.join(directory, "options.txt"), "w") as f:
                f.write("onboardAccessibility:false\nrenderDistance:4\n")
            if jar:
                with zipfile.ZipFile(os.path.join(directory, "mods", "ffmlprobe-1.jar"), "w") as archive:
                    for name, text in jar.items():
                        archive.writestr(name, text)
            seen.update(run, directory=directory)

        def command(minecraft, run, directory, options):
            seen["jvm"] = options.jvm
            return []

        options = argparse.Namespace(on=on, probe=probe, jvm=["-Done"])
        with mock.patch.object(corpus_run.game, "ROOT", self.folder), \
                mock.patch.multiple(corpus_run.smoke, prepare=prepare, command=command, launch=lambda *_: None):
            seen["result"] = corpus_run.run_side("26.3", dict(ITEM, dependencies=[]), [], side,
                                                 [dict(CHECK, commands="", needs=needs)], options)
        self.assertEqual(["-Done"], options.jvm, "one mod's needs must not stay for the next")
        return seen

    def test_a_check_that_needs_a_look_gets_the_probe_and_is_told_what_to_look_at(self):
        ran = self.needing("look=title look=leaves look=title")
        self.assertEqual(corpus_run.OURS + " harness " + corpus_run.PROBE_MOD, ran["mods"])
        self.assertEqual(["-Done", "-Dffml.probe.look=leaves,title"], ran["jvm"])
        plain = self.needing("")
        self.assertEqual(corpus_run.OURS + " harness", plain["mods"])
        self.assertEqual(["-Done"], plain["jvm"])

    def test_a_check_can_need_a_clients_option(self):
        ran = self.needing("option=onboardAccessibility:true option=maxFps:30")
        with open(os.path.join(ran["directory"], "options.txt")) as f:
            self.assertEqual("renderDistance:4\nonboardAccessibility:true\nmaxFps:30\n", f.read())
        self.assertEqual(corpus_run.OURS + " harness", ran["mods"])

    def test_a_check_can_need_a_setting_of_the_platform(self):
        for on in ("fabric", "platform"):
            ran = self.needing("setting=one.toml:shown=false setting=one.toml:count=3 setting=two.toml:a=1", on=on)
            for name, text in (("one.toml", "shown=false\ncount=3\n"), ("two.toml", "a=1\n")):
                with open(os.path.join(ran["directory"], "config", name)) as f:
                    self.assertEqual(text, f.read())
        for word in ("setting=one.toml", "setting=:a=1", "setting=../one.toml:a=1", "setting=one.toml:a"):
            with self.assertRaisesRegex(ValueError, "one-block"):
                corpus_run.needs([dict(CHECK, needs=word)])

    def test_a_check_can_need_the_probe_in_another_mod_language(self):
        jar = {"META-INF/neoforge.mods.toml": 'modLoader="javafml"\nloaderVersion="[1,)"\n', "a.class": "bytes"}
        for on in ("fabric", "platform"):
            # The probe's findings in another language are compared with nothing, and nothing waits for them on a server.
            ran = self.needing("language=klf", side="server", on=on, probe=True, jar=jar)
            self.assertEqual("", ran["commands"])
            self.assertEqual({"result": "failed", "why": ran["result"]["why"]}, ran["result"])
            self.assertNotIn("probe", ran["result"]["why"])
            with zipfile.ZipFile(os.path.join(ran["directory"], "mods", "ffmlprobe-1.jar")) as archive:
                self.assertEqual(b'modLoader="klf"\nloaderVersion="[1,)"\n', archive.read("META-INF/neoforge.mods.toml"))
                self.assertEqual(b"bytes", archive.read("a.class"))
        client = self.needing("language=klf", on="platform", probe=True, jar=jar)
        self.assertEqual("PROBE done", client["until"])
        self.assertIn(corpus_run.PROBE_MOD, self.needing("language=klf", jar=jar)["mods"])

    def test_the_probe_of_forge_is_given_another_mod_language_too(self):
        jar = {"META-INF/mods.toml": 'modLoader="javafml"\nloaderVersion="[47,)"\n'}
        ran = self.needing("language=klf", jar=jar)
        with zipfile.ZipFile(os.path.join(ran["directory"], "mods", "ffmlprobe-1.jar")) as archive:
            self.assertEqual(b'modLoader="klf"\nloaderVersion="[47,)"\n', archive.read("META-INF/mods.toml"))

    def test_a_probe_that_names_no_mod_language_cannot_be_given_another(self):
        with self.assertRaisesRegex(corpus_run.game.GameError, "no modLoader"):
            self.needing("language=klf", jar={"META-INF/neoforge.mods.toml": 'loaderVersion="[1,)"\n'})

    def test_a_need_nothing_can_give_is_refused(self):
        for word in ("lok=title", "look", "look="):
            with self.assertRaisesRegex(ValueError, "one-block"):
                corpus_run.needs([dict(CHECK, needs=word)])
        self.assertEqual({"look": [], "option": [], "setting": [], "language": []}, corpus_run.needs([CHECK]))

    def test_every_check_of_the_corpus_is_one_that_can_run(self):
        rows = check_log.table("corpus-checks.tsv")
        for row in rows:
            corpus_run.needs([row])
            re.compile(re.sub(r"^(?:!|#\d+ )", "", row["pattern"]))
            if "option=" in row["needs"]:
                self.assertEqual("client", row["side"], row["id"])

    def test_the_platform_runs_a_client_only_with_the_probe(self):
        self.assertEqual(["server"], self.sides("--on", "platform"))
        self.assertEqual(["server", "client"], self.sides("--on", "platform", "--probe"))
        self.assertEqual(["client"], self.sides("--on", "platform", "--probe", "--side", "client"))
        with self.assertRaises(SystemExit):
            self.sides("--on", "platform", "--side", "client")


if __name__ == "__main__":
    unittest.main()
