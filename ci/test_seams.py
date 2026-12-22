"""Tests of how the seam rankings of the versions are put together, and of what ci/seams.py refuses or reports."""
import contextlib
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
    def test_a_jar_that_could_not_be_read_is_said_on_stderr(self):
        with tempfile.TemporaryDirectory() as folder:
            def tool(command, **_):
                with open(command[command.index("--out") + 1], "w") as f:
                    json.dump(result(skipped=[SKIPPED]), f)

            said = io.StringIO()
            with mock.patch.object(seams, "OUT", folder), \
                    mock.patch.object(seams, "jars", return_value=([], "patched.jar", [])), \
                    mock.patch.object(seams, "corpus", return_value=([], [])), \
                    mock.patch.object(seams.game, "java", return_value="java"), \
                    mock.patch.object(seams.subprocess, "run", side_effect=tool), \
                    contextlib.redirect_stderr(said), contextlib.redirect_stdout(io.StringIO()):
                seams.run("26.3", None, folder)
        self.assertIn("26.3: could not read bundle.jar > META-INF/jarjar/damaged.jar: Not a valid zip/jar file\n", said.getvalue())


class TargetTest(unittest.TestCase):
    """docs/SEAMS.md is only for a run that can say all it says; any other goes to build/seams."""

    def written(self, arguments=(), built=seams.neoforge_versions()):
        with tempfile.TemporaryDirectory() as folder:
            for minecraft in built:
                runtime = os.path.join(folder, "neoforge", minecraft, "build", "runtime", "runtime.jar")
                os.makedirs(os.path.dirname(runtime))
                open(runtime, "w").close()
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

    def test_a_part_of_the_versions_or_another_list_of_mods_keeps_the_page(self):
        written, said = self.written([seams.DEVELOPED])
        self.assertEqual((False, True), (written, "not every version" in said))
        written, said = self.written(["--mod-list", "mods.txt"])
        self.assertEqual((False, True), (written, "the mods weren't the corpus" in said))


if __name__ == "__main__":
    unittest.main()
