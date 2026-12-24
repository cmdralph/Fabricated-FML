"""Tests of how the seam rankings of the versions are put together, and of what ci/seams.py refuses or reports."""
import contextlib
import hashlib
import io
import json
import os
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import seams  # noqa: E402

SKIPPED = {"jar": "bundle.jar > META-INF/jarjar/damaged.jar", "reason": "Not a valid zip/jar file"}
RUNTIME = "neoforge/%s/build/runtime/runtime.jar"
LISTING = ".cache/generated/%s/hooks/listing.json"


def put(path):
    os.makedirs(os.path.dirname(path))
    open(path, "w").close()


def result(found=(), unsupported=(), skipped=()):
    """What the tool writes for one version, as far as the script reads it."""
    totals = dict.fromkeys(("seams", "seamsReached", "hookPoints", "hookPoints-done", "hookPoints-generated", "hookPoints-open",
                            "mods", "methodsWithHooks"), 0)
    totals.update(seams=len(found), modsUnsupported=len(unsupported))
    return {"totals": totals, "seams": list(found), "unsupported": list(unsupported),
            "skipped": {"jars": list(skipped), "classes": [], "files": []}}


def seam(name, mods, status="open", side="both", points=1):
    return {"id": name, "mods": mods, "status": status, "side": side, "points": [{}] * points}


class MergeTest(unittest.TestCase):
    def test_seams_are_ranked_by_mods_over_the_versions_then_the_developed_one_then_points_then_id(self):
        merged = seams.merge({
            "26.2": result([seam("b", 1), seam("c", 2), seam("older", 5), seam("e", 1), seam("d", 1)]),
            seams.DEVELOPED: result([seam("b", 2), seam("c", 1), seam("e", 1), seam("d", 1, points=2), seam("a", 1)]),
        })
        self.assertEqual(["older", "b", "c", "d", "e", "a"], [row["id"] for row in merged])
        self.assertEqual({"26.2": 5}, merged[0]["mods"])

    def test_a_seam_is_part_where_the_versions_differ_and_client_only_where_every_one_says_so(self):
        rows = {row["id"]: row for row in seams.merge({
            "26.2": result([seam("differs", 0, "done", "client"), seam("same", 0, "done", "client", points=3)]),
            seams.DEVELOPED: result([seam("differs", 0, "open", "both"), seam("same", 0, "done", "client", points=2)]),
        })}
        self.assertEqual(("part", "both"), (rows["differs"]["status"], rows["differs"]["side"]))
        self.assertEqual(("done", "client", 2), (rows["same"]["status"], rows["same"]["side"], rows["same"]["points"]))


class PageTest(unittest.TestCase):
    def test_the_page_ranks_what_is_reached_and_lists_the_rest_and_the_unsupported(self):
        page = seams.page({
            "26.2": result([seam("event:Join", 2), seam("event:Idle", 0)]),
            "26.3": result([seam("data:data_maps", 1, points=0), seam("event:Idle", 0)],
                           unsupported=[{"mod": "a.jar", "reasons": ["one", "two"]}]),
        })
        self.assertIn("| Rank | Seam | 26.2 | 26.3 | Hook points | Side | Status |\n|--:|---|--:|--:|--:|---|---|\n"
                      "| 1 | `event:Join` | 2 | - | 1 | both | open |\n| 2 | `data:data_maps` | - | 1 | 0 | both | open |\n", page)
        self.assertIn("### 26.3: 1\n\n- a.jar: one; two", page)
        self.assertTrue(page.endswith("## Seams no mod reaches\n\n1 seams.\n\n`event:Idle`\n"), page)

    def test_the_page_names_each_jar_that_could_not_be_read_with_why(self):
        page = seams.page({"26.2": result(), "26.3": result(skipped=[SKIPPED])})
        section = page[page.index("## Jars that could not be read"):page.index("## Seams no mod reaches")]
        self.assertIn("### 26.2: 0", section)
        self.assertIn("### 26.3: 1\n\n- bundle.jar > META-INF/jarjar/damaged.jar: Not a valid zip/jar file", section)


class RunTest(unittest.TestCase):
    def setUp(self):
        self.commands = []

    def said(self, *files):
        """What a run says on stderr, with these files in the checkout it takes the built things from."""
        with tempfile.TemporaryDirectory() as folder:
            for name in files:
                put(os.path.join(folder, name))

            def tool(command, **_):
                self.commands.append([part.replace(folder + os.sep, "") for part in command])
                with open(command[command.index("--out") + 1], "w") as f:
                    json.dump(result(skipped=[SKIPPED]), f)

            said = io.StringIO()
            with mock.patch.object(seams, "OUT", folder), \
                    mock.patch.object(seams, "jars", return_value=([], "patched.jar", [])), \
                    mock.patch.object(seams, "ranked_jars", return_value=([], [])), \
                    mock.patch.object(seams.game, "java", return_value="java"), \
                    mock.patch.object(seams.subprocess, "run", side_effect=tool), \
                    contextlib.redirect_stderr(said), contextlib.redirect_stdout(io.StringIO()):
                seams.run("26.3", None, folder)
            return said.getvalue()

    def test_a_jar_that_could_not_be_read_is_said_on_stderr(self):
        self.assertIn("26.3: could not read bundle.jar > META-INF/jarjar/damaged.jar: Not a valid zip/jar file\n", self.said())

    def test_the_program_is_told_what_is_built_and_what_is_generated(self):
        said = self.said(RUNTIME % "26.3", LISTING % "26.3")
        self.assertNotIn("counts as open", said)
        command = self.commands[0]
        self.assertEqual(RUNTIME % "26.3", command[command.index("--ours") + 1])
        self.assertEqual(LISTING % "26.3", command[command.index("--listing") + 1])

    def test_a_run_without_them_says_what_that_makes_of_the_numbers(self):
        said = self.said()
        self.assertIn("so every hook of a mixin counts as open", said)
        self.assertIn("so every generated hook counts as open", said)
        self.assertFalse({"--ours", "--listing"} & set(self.commands[0]))


class TargetTest(unittest.TestCase):
    """docs/SEAMS.md is only for a run that can say all it says; any other goes to build/seams."""

    def written(self, arguments=(), built=seams.neoforge_versions(), generated=seams.neoforge_versions()):
        with tempfile.TemporaryDirectory() as folder:
            for name in [RUNTIME % minecraft for minecraft in built] + [LISTING % minecraft for minecraft in generated]:
                put(os.path.join(folder, name))
            out, page = os.path.join(folder, "out"), os.path.join(folder, "SEAMS.md")
            said = io.StringIO()
            with mock.patch.object(seams, "OUT", out), mock.patch.object(seams, "PAGE", page), \
                    mock.patch.object(seams, "run", return_value=result()), \
                    mock.patch.object(sys, "argv", ["seams.py", "--runtimes", folder] + list(arguments)), \
                    contextlib.redirect_stderr(said), contextlib.redirect_stdout(io.StringIO()):
                seams.main()
            self.assertNotEqual(os.path.isfile(page), os.path.isfile(os.path.join(out, "SEAMS.md")))
            return os.path.isfile(page), said.getvalue()

    def test_a_run_of_everything_writes_the_page(self):
        self.assertEqual((True, ""), self.written())

    def test_a_missing_runtime_library_keeps_the_page_and_says_why(self):
        known = seams.neoforge_versions()
        written, said = self.written(built=known[1:])
        self.assertFalse(written)
        self.assertIn("no runtime library is built for %s" % known[0], said)

    def test_a_missing_listing_of_hooks_keeps_the_page_and_says_why(self):
        known = seams.neoforge_versions()
        written, said = self.written(generated=known[:-1])
        self.assertFalse(written)
        self.assertIn("no hooks are generated for %s" % known[-1], said)

    def test_a_part_of_the_versions_or_another_list_of_mods_keeps_the_page(self):
        written, said = self.written([seams.DEVELOPED])
        self.assertEqual((False, True), (written, "not every version" in said))
        written, said = self.written(["--mod-list", "mods.txt"])
        self.assertEqual((False, True), (written, "the mods weren't the corpus" in said))


class ForgeTest(unittest.TestCase):
    """A Forge version has its own page, its own platform file, and the names the build wrote."""

    def test_the_tool_is_told_that_it_is_forges_and_given_the_table_of_names(self):
        with tempfile.TemporaryDirectory() as folder:
            commands = []

            def tool(command, **_):
                commands.append(command)
                with open(command[command.index("--out") + 1], "w") as f:
                    json.dump(result(), f)

            with mock.patch.object(seams, "OUT", folder), \
                    mock.patch.object(seams, "jars", return_value=([], "patched.jar", [])), \
                    mock.patch.object(seams, "ranked_jars", return_value=([], [])), \
                    mock.patch.object(seams.api_check, "built", return_value="names.txt"), \
                    mock.patch.object(seams.game, "java", return_value="java"), \
                    mock.patch.object(seams.subprocess, "run", side_effect=tool), \
                    contextlib.redirect_stderr(io.StringIO()), contextlib.redirect_stdout(io.StringIO()):
                seams.run("1.20.1", None, folder)
                seams.run(seams.DEVELOPED, None, folder)
        forge, neoforge = commands
        self.assertEqual(["--kind", "forge", "--names", "names.txt"], forge[forge.index("--kind"):][:4])
        self.assertIn(os.path.join("forge", "src", "main", "resources"), forge[forge.index("--config") + 1])
        self.assertNotIn("--kind", neoforge)

    def test_the_patched_game_must_have_been_built(self):
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(seams.game, "CACHE", folder):
            with self.assertRaisesRegex(seams.game.GameError, "patched.jar is not there: run scripts/build.sh 1.20.1"):
                seams.jars("1.20.1")

    def written(self, built):
        with tempfile.TemporaryDirectory() as folder:
            if built:
                put(os.path.join(folder, "forge/1.20.1/build/runtime/runtime.jar"))
                put(os.path.join(folder, LISTING % "1.20.1"))
            out, page = os.path.join(folder, "out"), os.path.join(folder, "SEAMS.md")
            with mock.patch.object(seams, "OUT", out), mock.patch.object(seams, "PAGE", page), \
                    mock.patch.object(seams, "run", return_value=result([seam("event:Join", 1)])), \
                    mock.patch.object(sys, "argv", ["seams.py", "--runtimes", folder, "1.20.1"]), \
                    contextlib.redirect_stderr(io.StringIO()), contextlib.redirect_stdout(io.StringIO()):
                seams.main()
            self.assertEqual([], [name for name in (page, os.path.join(out, "SEAMS.md")) if os.path.exists(name)])
            target = os.path.join(folder if built else out, "SEAMS-1.20.1.md")
            with open(target) as f:
                return f.read()

    def test_its_page_is_its_own_and_leaves_that_of_neoforge(self):
        page = self.written(built=True)
        self.assertIn("Generated by `scripts/seams.sh 1.20.1`; don't edit. Each seam is a family of places where Forge's "
                      "patched Minecraft calls into Forge.", page)
        self.assertNotIn("NeoForge", page)

    def test_without_its_runtime_library_the_page_is_kept(self):
        self.assertIn("| 1 | `event:Join` | 1 |", self.written(built=False))


class CorpusJarsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        for name in ("ROOT", "CACHE"):
            patched = mock.patch.object(seams.game, name, folder.name)
            patched.start()
            self.addCleanup(patched.stop)
        entries = [{"version": version, "file": version + ".jar", "size": 3, "sha512": hashlib.sha512(b"jar").hexdigest()}
                   for version in ("mod1", "library1")]
        os.makedirs(os.path.join(folder.name, "ci", "corpus"))
        with open(os.path.join(folder.name, "ci", "corpus", "26.3.json"), "w") as f:
            json.dump({"mods": entries[:1], "dependencies": entries[1:]}, f)
        self.paths = [seams.corpus.mod_path(entry, folder.name) for entry in entries]
        for path in self.paths:
            self.put(path, b"jar")

    def put(self, path, content):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(content)

    def test_the_mods_are_ranked_and_their_dependencies_are_not(self):
        self.assertEqual((self.paths[:1], self.paths[1:]), seams.ranked_jars("26.3", None))

    def test_a_file_that_is_not_the_pinned_one_is_not_ranked(self):
        for content in (b"raj", b"jar and more"):
            self.put(self.paths[1], content)
            with self.assertRaisesRegex(seams.game.GameError, "library1.jar is missing or is not the pinned file"):
                seams.ranked_jars("26.3", None)

    def test_a_file_that_was_not_fetched_is_named(self):
        os.remove(self.paths[0])
        with self.assertRaisesRegex(seams.game.GameError, "mod1.jar is missing"):
            seams.ranked_jars("26.3", None)


if __name__ == "__main__":
    unittest.main()
