"""Tests of the smoke runner's launches."""
import argparse
import os
import sys
import tempfile
import time
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import smoke  # noqa: E402

# A client that prints a line and then runs until it is stopped.
STAYS = "import time; print('all done', flush=True); time.sleep(60)"


class LaunchTest(unittest.TestCase):
    def status(self, script, until="", option=None, timeout=20):
        with tempfile.TemporaryDirectory() as folder:
            options = argparse.Namespace(timeout=timeout, until=option, settle=0)
            run = {"side": "client", "until": until, "commands": ""}
            smoke.launch([sys.executable, "-c", script], run, folder, 1, options)
            with open(os.path.join(folder, "status-1.txt")) as f:
                return f.read().strip()

    def test_a_run_stops_its_client_at_its_line(self):
        start = time.time()
        self.assertEqual("exit 0", self.status(STAYS, until="all done"))
        self.assertLess(time.time() - start, 15)

    def test_the_runs_line_wins_over_the_option(self):
        self.assertEqual("exit 0", self.status(STAYS, until="all done", option="never printed"))
        self.assertEqual("exit 0", self.status(STAYS, option="all done"))

    def test_a_client_that_never_shows_the_line_times_out(self):
        self.assertEqual("timeout after 1 s", self.status(STAYS, until="never printed", timeout=1))

    def test_a_client_that_dies_before_the_line_keeps_its_status(self):
        self.assertEqual("exit 3", self.status("raise SystemExit(3)", until="all done"))


if __name__ == "__main__":
    unittest.main()
