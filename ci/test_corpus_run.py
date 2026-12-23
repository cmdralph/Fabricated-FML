import argparse
import json
import os
import tempfile
import unittest
from unittest import mock

import check_log
import corpus_run

ITEM = {"slug": "one", "project": "P1", "file": "one (new)-1.0.jar", "dependencies": ["P2"], "version_number": "1.0"}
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
        options = argparse.Namespace(on="fabric")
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
        self.assertEqual("one-server", seen["world"])
        folder = os.path.join(self.folder, "run", "26.3", "corpus", "one-client", "mods")
        self.assertEqual(sorted(e["file"] for e in (ITEM, LIBRARY, SMALL)), sorted(os.listdir(folder)))


if __name__ == "__main__":
    unittest.main()
