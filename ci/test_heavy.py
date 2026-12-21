"""Tests of scripts/heavy.sh: one job at a time, stale locks, and only its own processes stopped."""
import os
import shutil
import subprocess
import tempfile
import time
import unittest

SCRIPT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "scripts", "heavy.sh")


class HeavyTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = os.path.realpath(self.folder.name)
        os.mkdir(os.path.join(self.root, "scripts"))
        self.script = shutil.copy2(SCRIPT, os.path.join(self.root, "scripts", "heavy.sh"))
        self.lock = os.path.join(self.root, ".heavy.lock")
        self.environment = {k: v for k, v in os.environ.items() if k != "FFML_HEAVY"}

    def run_job(self, *command, **options):
        return subprocess.run([self.script] + list(command), env=self.environment, stdout=subprocess.PIPE,
                              stderr=subprocess.STDOUT, timeout=60, **options)

    def test_passes_the_status_on_and_frees_the_lock(self):
        self.assertEqual(0, self.run_job("true").returncode)
        self.assertEqual(3, self.run_job("bash", "-c", "exit 3").returncode)
        self.assertFalse(os.path.exists(self.lock))

    def test_a_job_inside_a_job_does_not_wait_for_itself(self):
        self.assertEqual(b"inner\n", self.run_job(self.script, "echo", "inner").stdout)

    def test_two_jobs_run_one_after_the_other(self):
        log = os.path.join(self.root, "log")
        job = "echo start >> '%s'; sleep 2; echo end >> '%s'" % (log, log)
        jobs = [subprocess.Popen([self.script, "bash", "-c", job], env=self.environment, stderr=subprocess.DEVNULL)
                for _ in range(2)]
        self.assertEqual([0, 0], [j.wait(60) for j in jobs])
        with open(log) as f:
            self.assertEqual(["start", "end"] * 2, f.read().split())

    def test_takes_over_the_lock_of_a_process_that_is_gone(self):
        gone = subprocess.Popen(["true"])
        gone.wait()
        os.mkdir(self.lock)
        with open(os.path.join(self.lock, "holder"), "w") as f:
            f.write("%d\nlong ago\nold job\n" % gone.pid)
        result = self.run_job("echo", "ran")
        self.assertIn(b"taking over", result.stdout)
        self.assertIn(b"ran", result.stdout)

    def test_a_timeout_stops_the_job_and_its_children_only(self):
        bystander = subprocess.Popen(["sleep", "30"])
        self.addCleanup(bystander.wait)
        self.addCleanup(bystander.kill)
        pid_file = os.path.join(self.root, "child")
        result = self.run_job("--timeout", "2", "bash", "-c", "sleep 30 & echo $! > '%s'; wait" % pid_file)
        self.assertEqual(124, result.returncode)
        time.sleep(0.5)
        with open(pid_file) as f:
            child = int(f.read())
        with self.assertRaises(OSError):
            os.kill(child, 0)
        self.assertIsNone(bystander.poll())


if __name__ == "__main__":
    unittest.main()
