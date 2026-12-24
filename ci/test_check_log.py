"""Tests of the log checker: a check that can't fail would prove nothing."""
import os
import struct
import sys
import tempfile
import unittest
import zipfile
import zlib
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import game  # noqa: E402

RUN = {"run": "server", "side": "server"}


def row(**cells):
    base = {"id": "x", "versions": "*", "side": "server", "runs": "*", "file": "out", "pattern": "yes", "description": ""}
    return dict(base, **cells)


def png(rows, method=0):
    """An RGB PNG of rows of (r, g, b), each line filtered with one method (0 none, 1 sub, 2 up)."""
    width, raw, previous = len(rows[0]), b"", None
    for line in rows:
        flat = bytes(v for pixel in line for v in pixel)
        above = previous or bytes(len(flat))
        if method == 1:
            coded = bytes((v - (flat[i - 3] if i >= 3 else 0)) & 255 for i, v in enumerate(flat))
        elif method == 2:
            coded = bytes((v - above[i]) & 255 for i, v in enumerate(flat))
        else:
            coded = flat
        raw += bytes([method]) + coded
        previous = flat

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, len(rows), 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


class CheckLogTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.write("out-1.txt", "yes\nno crash here\n")

    def write(self, name, text):
        path = os.path.join(self.folder.name, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(text if isinstance(text, bytes) else text.encode())

    def failed(self, *rows, **run):
        return check_log.check("26.3", dict(RUN, **run), self.folder.name, list(rows))

    def test_a_missing_line_fails(self):
        self.assertEqual(["x"], self.failed(row(pattern="absent")))
        self.assertEqual([], self.failed(row()))

    def test_a_forbidden_line_fails(self):
        self.assertEqual(["x"], self.failed(row(pattern="!no crash")))
        self.assertEqual([], self.failed(row(pattern="!absent")))

    def test_a_count_has_to_match(self):
        self.assertEqual([], self.failed(row(pattern="#1 yes")))
        self.assertEqual(["x"], self.failed(row(pattern="#2 yes")))

    def test_a_missing_file_fails_what_it_should_show(self):
        self.assertEqual(["x"], self.failed(row(file="report")))
        self.assertEqual(["x"], self.failed(row(file="out#2")))

    def test_the_second_launch_has_its_own_files(self):
        self.write("out-2.txt", "second\n")
        self.assertEqual([], self.failed(row(file="out#2", pattern="second")))

    def test_a_hosts_files_are_read_from_its_own_folder(self):
        for name, text in (("out-1.txt", "served\n"), ("out-2.txt", "again\n"), ("status-1.txt", "exit 0\n"),
                           ("report-1.txt", "Translated: 0\n")):
            self.write("host/" + name, text)
        for file, pattern in (("out", "served"), ("out#2", "again"), ("status", "^exit 0$"), ("report", "Translated")):
            self.assertEqual([], self.failed(row(file="host:" + file, pattern=pattern)), file)
            self.assertEqual(["x"], self.failed(row(file=file, pattern=pattern)), file)
        self.assertEqual(["x"], self.failed(row(file="host:out", pattern="no crash here")))
        self.assertEqual([], self.failed(row(file="host:crash", pattern="!.")))
        self.write("host/crash-reports/crash.txt", "boom\n")
        self.assertEqual(["x"], self.failed(row(file="host:crash", pattern="!.")))
        self.assertEqual([], self.failed(row(file="crash", pattern="!.")))

    def test_a_crash_report_fails(self):
        self.assertEqual([], self.failed(row(file="crash", pattern="!.")))
        self.write("crash-reports/crash.txt", "boom\n")
        self.assertEqual(["x"], self.failed(row(file="crash", pattern="!.")))

    def test_a_run_without_checks_fails(self):
        self.assertEqual(["no-checks"], self.failed(row(runs="other")))
        self.assertEqual(["no-checks"], self.failed(row(versions="26.2")))
        self.assertEqual(["no-checks"], self.failed(row(side="client")))

    def test_names(self):
        self.assertTrue(check_log.names("* !a", "b"))
        self.assertFalse(check_log.names("* !a", "a"))
        self.assertTrue(check_log.names("26.3,26.4.1", "26.4.1"))
        self.assertFalse(check_log.names("26.3", "26.4.1"))

    def test_colours_of_a_blank_and_a_drawn_frame(self):
        blank = [[(1, 2, 3)] * 16] * 16
        drawn = [[(x, y, x * y % 256) for x in range(16)] for y in range(16)]
        for method in (0, 1, 2):
            self.write("screenshots/harness.png", png(blank, method))
            self.assertEqual(["colours 1"], check_log.lines_of(self.folder.name, "shot"))
            self.write("screenshots/harness.png", png(drawn, method))
            self.assertEqual(["colours 256"], check_log.lines_of(self.folder.name, "shot"))

    def test_a_file_of_the_config_folder_is_read_by_its_path(self):
        self.assertEqual([], check_log.lines_of(self.folder.name, "config/one/General.toml"))
        self.write("config/one/General.toml", "[general]\n\tsize = 1\n")
        self.assertEqual(["[general]", "\tsize = 1"], check_log.lines_of(self.folder.name, "config/one/General.toml"))

    def test_the_manifests_are_consistent(self):
        runs, checks = check_log.table("runs.tsv"), check_log.table("checks.tsv")
        known = {r["run"] for r in runs}
        for run in runs:
            self.assertIn(run["side"], ("server", "client"))
            self.assertIn(run["on"], ("fabric", "platform"))
            self.assertIn(run["world"], known | {""})
            self.assertGreaterEqual(int(run["launches"]), 1)
        for check in checks:
            for name in check["runs"].split():
                self.assertIn(name.lstrip("!"), known | {"*"}, check["id"])
            self.assertTrue(check["description"], check["id"])
            check_log.holds(check["pattern"], [])
        for run in runs:
            for version in game.VERSIONS["versions"]:
                if check_log.names(run["versions"], version):
                    self.assertTrue(any(check_log.applies(c, version, run) for c in checks), run["run"])

    def test_the_hosts_are_consistent(self):
        runs, checks = check_log.table("runs.tsv"), check_log.table("checks.tsv")
        by_name = {r["run"]: r for r in runs}
        hosted = [r for r in runs if r["host"]]
        self.assertTrue(hosted)
        for run in hosted:
            host = by_name[run["host"]]
            self.assertEqual(("client", ""), (run["side"], run["world"]), run["run"])
            self.assertEqual("server", host["side"], run["run"])
            for version in game.VERSIONS["versions"]:
                if check_log.names(run["versions"], version):
                    self.assertTrue(check_log.names(host["versions"], version), run["run"])
                    # Whatever else a hosted run shows, it has to show that its server ran to the end and well.
                    applying = {c["file"] for c in checks if check_log.applies(c, version, run)}
                    self.assertLessEqual({"host:status", "host:out", "host:crash"}, applying, run["run"])
        for check in checks:
            if check["file"].startswith("host:"):
                for run in runs:
                    if any(check_log.applies(check, v, run) for v in game.VERSIONS["versions"]):
                        self.assertTrue(run["host"], check["id"] + " reads a host that " + run["run"] + " lacks")


class GameTest(unittest.TestCase):
    def test_the_loaders_library_wins(self):
        first = [("org.ow2.asm:asm:9.9", "new")]
        second = [("org.ow2.asm:asm:9.6", "old"), ("a:b:1", "ab"), ("a:b:1:natives-macos", "natives")]
        self.assertEqual(["new", "ab", "natives"], game.merge_class_path(first, second))

    def test_maven_paths(self):
        self.assertEqual("a/b/c/1/c-1.jar", game.maven_path("a.b:c:1"))
        self.assertEqual("a/b/c/1/c-1-x.zip", game.maven_path("a.b:c:1:x@zip"))

    def arguments(self, **where):
        """The game arguments of a client's command, from rules as Mojang's version file has them."""
        rules = [{"rules": [{"action": "allow", "features": {"is_quick_play_" + kind: True}}],
                  "value": ["--quickPlay" + kind.title(), "${quickPlay%s}" % kind.title()]}
                 for kind in ("singleplayer", "multiplayer")]
        version = {"libraries": [], "assetIndex": {"id": "1"}, "arguments": {"game": rules}}
        patches = {"vanilla": lambda m: version, "fetch_all": lambda items: None, "install_assets": lambda g: None,
                   "named_game": lambda m, profile: "client.jar", "java": lambda v: "java"}
        with mock.patch.multiple(game, **patches):
            command = game.client_command("26.3", {"id": "p", "libraries": [], "mainClass": "Main"}, "root", "dir", [],
                                          **where)
        return command[command.index("Main") + 1:]

    def test_a_client_plays_a_world_or_joins_a_server(self):
        self.assertEqual(["--quickPlaySingleplayer", "world"], self.arguments(world="world"))
        self.assertEqual(["--quickPlayMultiplayer", "127.0.0.1:25000"],
                         self.arguments(world=None, server="127.0.0.1:25000"))
        self.assertEqual([], self.arguments(world=None))

    def test_rules(self):
        self.assertTrue(game.allowed(None))
        self.assertFalse(game.allowed([{"action": "allow", "os": {"name": "none"}}]))
        self.assertFalse(game.allowed([{"action": "allow", "features": {"is_demo_user": True}}]))
        self.assertTrue(game.allowed([{"action": "allow", "features": {"quick": True}}], {"quick"}))


class BackupTest(unittest.TestCase):
    """The check that a mod really wrote its backup."""
    ROW = row(file="zips", pattern=r"holds (.*/)?level\.dat$")

    def failed(self, change=lambda path: None):
        with tempfile.TemporaryDirectory() as folder:
            os.makedirs(os.path.join(folder, "simplebackups", "chain"))
            path = os.path.join(folder, "simplebackups", "chain", "full.zip")
            with zipfile.ZipFile(path, "w") as archive:
                archive.writestr("world/level.dat", "the level" * 100)
            change(path)
            return check_log.check("26.3", RUN, folder, [self.ROW])

    def test_an_intact_backup_of_the_world_passes(self):
        self.assertEqual([], self.failed())

    def test_no_backup_fails(self):
        self.assertEqual(["x"], self.failed(os.remove))

    def test_a_damaged_backup_fails(self):
        def damage(path):
            with open(path, "r+b") as f:
                f.seek(60)
                f.write(b"wrong")
        self.assertEqual(["x"], self.failed(damage))


if __name__ == "__main__":
    unittest.main()
