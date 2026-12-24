import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import touched  # noqa: E402

NEOFORGE = ["26.1.2", "26.2", "26.3", "26.4.1"]
VERSIONS = dict(dict.fromkeys(NEOFORGE, "neoforge"), **{"1.20.1": "forge"})


class TouchedTest(unittest.TestCase):
    def touched(self, *files):
        return touched.touched(files, VERSIONS)

    def test_a_versions_own_files_touch_only_it(self):
        self.assertEqual(["26.2", "26.3"], self.touched("neoforge/26.3/build.gradle", "harness/26.2/src/A.java", "docs/RESEARCH.md"))
        self.assertEqual(["1.20.1"], self.touched("testmods/1.20.1/build.gradle"))

    def test_a_platforms_files_touch_its_versions(self):
        for path in ("neoforge/src/runtime/A.java", "neoforge/neoforge.gradle"):
            self.assertEqual(NEOFORGE, self.touched(path), path)
        self.assertEqual(["1.20.1"], self.touched("forge/src/runtime/A.java"))

    def test_shared_files_touch_every_version(self):
        for path in ("core/src/A.java", "ci/versions.json"):
            self.assertEqual(NEOFORGE + ["1.20.1"], self.touched(path), path)

    def test_documentation_touches_none(self):
        self.assertEqual([], self.touched("README.md", "docs/KICKOFF.md", "work/progress/main.md", "NOTICE"))

    def test_a_version_that_this_checkout_does_not_build_is_not_touched(self):
        self.assertEqual([], touched.touched(["harness/1.20.1/src/A.java"], dict.fromkeys(NEOFORGE, "neoforge")))

    def test_every_version_with_a_folder_is_built(self):
        self.assertEqual(VERSIONS, touched.built())


if __name__ == "__main__":
    unittest.main()
