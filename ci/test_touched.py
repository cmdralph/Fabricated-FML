import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from touched import touched  # noqa: E402

ALL = ["26.1.2", "26.2", "26.3", "26.4.1"]


class TouchedTest(unittest.TestCase):
    def test_a_versions_own_files_touch_only_it(self):
        self.assertEqual(["26.2", "26.3"], touched(["neoforge/26.3/build.gradle", "harness/26.2/src/A.java", "docs/RESEARCH.md"]))

    def test_shared_files_touch_every_version(self):
        for path in ("core/src/A.java", "neoforge/src/runtime/A.java", "neoforge/neoforge.gradle", "ci/versions.json"):
            self.assertEqual(ALL, touched([path]), path)

    def test_documentation_and_other_platforms_touch_none(self):
        self.assertEqual([], touched(["README.md", "docs/KICKOFF.md", "work/progress/main.md", "NOTICE", "harness/1.20.1/src/A.java"]))


if __name__ == "__main__":
    unittest.main()
