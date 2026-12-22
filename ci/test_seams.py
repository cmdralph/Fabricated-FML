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


class PageTest(unittest.TestCase):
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


if __name__ == "__main__":
    unittest.main()
