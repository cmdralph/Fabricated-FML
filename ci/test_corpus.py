"""Tests of how the mod corpus is picked, pinned and downloaded, against a made-up Modrinth."""
import email.message
import hashlib
import io
import json
import os
import sys
import tempfile
import unittest
import urllib.error
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import corpus  # noqa: E402

MC = "26.3"


def version(project, name="1", loaders=("neoforge",), minecraft=(MC,), kind="release", date="2026-01-01", needs=(),
            file=None, url=None):
    identity = "%sv%s" % (project, name)
    file = file or identity + ".jar"
    return {"id": identity, "project_id": project, "version_number": name, "loaders": list(loaders),
            "game_versions": list(minecraft), "version_type": kind, "date_published": date, "dependencies": list(needs),
            "files": [{"primary": False, "filename": "sources.jar", "url": "", "size": 0, "hashes": {"sha512": ""}},
                      {"primary": True, "filename": file, "url": url or "https://cdn.modrinth.com/data/" + file,
                       "size": 3, "hashes": {"sha512": "abc"}}]}


def need(project=None, pin=None, kind="required", file=None):
    return {"project_id": project, "version_id": pin, "dependency_type": kind, "file_name": file}


class FakeModrinth:
    """Projects in the order of their downloads, each with its versions."""

    def __init__(self, mods, libraries=(), types=None):
        self.hits = [project for project, _ in mods]
        self.versions = dict(list(mods) + list(libraries))
        self.types = types or {}
        self.searched = []

    def get(self, path, **params):
        if path == "/search":
            self.searched.append(params["offset"])
            page = self.hits[params["offset"]:params["offset"] + params["limit"]]
            return {"total_hits": len(self.hits),
                    "hits": [{"project_id": p, "project_type": self.types.get(p, "mod")} for p in page]}
        if path == "/projects":
            return [{"id": p, "slug": p + "-slug", "downloads": 1000 - list(self.versions).index(p),
                     "client_side": "required", "server_side": "optional", "license": {"id": "MIT"},
                     "categories": ["utility"]} for p in params["ids"] if p in self.versions]
        if path.startswith("/version/"):
            found = [v for versions in self.versions.values() for v in versions if v["id"] == path.split("/")[2]]
            return found[0] if found else None
        if path.count("/") == 2:
            project = path.split("/")[2][:-len("-slug")]
            return {"id": project} if project in self.versions else None
        wanted = params["game_versions"][0]
        return [v for v in self.versions.get(path.split("/")[2], []) if wanted in v["game_versions"]]


def mod(project, *versions, **fields):
    return project, list(versions) or [version(project, **fields)]


def built(api, unlisted=()):
    with mock.patch.object(corpus.check_log, "table", lambda name: list(unlisted)):
        return corpus.build(api, MC, "2026-01-02")


def says(mod, needs, build="", versions=MC):
    return {"id": mod + "-" + needs, "mod": mod + "-slug", "versions": versions, "needs": needs + "-slug", "build": build}


def slugs(entries):
    return [entry["slug"] for entry in entries]


class PickTest(unittest.TestCase):
    def test_a_fabric_or_quilt_build_for_this_version_excludes_a_mod(self):
        api = FakeModrinth([mod("a", version("a"), version("a", "2", loaders=["fabric"])),
                            mod("b", version("b", loaders=["neoforge", "quilt"])), mod("c")])
        self.assertEqual(["c-slug"], slugs(built(api)["mods"]))

    def test_fabric_for_another_version_only_keeps_a_mod(self):
        api = FakeModrinth([mod("a", version("a"), version("a", "2", loaders=["fabric"], minecraft=["26.2"]))])
        self.assertEqual(["a-slug"], slugs(built(api)["mods"]))

    def test_a_mod_needs_a_build_for_this_version_and_loader_and_to_be_a_mod(self):
        api = FakeModrinth([mod("a", loaders=["forge"]), mod("b", minecraft=["26.2"]), mod("c"), mod("d")],
                           types={"c": "modpack"})
        data = built(api)
        self.assertEqual(["d-slug"], slugs(data["mods"]))
        self.assertEqual((4, 4, True), (data["hits_looked_at"], data["hits_total"], data["fewer_than_50"]))

    def test_releases_win_over_newer_betas_and_betas_over_alphas(self):
        api = FakeModrinth([
            mod("a", version("a", "old", date="2026-01-01"), version("a", "new", date="2026-02-01"),
                version("a", "beta", kind="beta", date="2026-03-01")),
            mod("b", version("b", "alpha", kind="alpha", date="2026-03-01"), version("b", "beta", kind="beta"))])
        data = built(api)
        self.assertEqual(["avnew", "bvbeta"], [e["version"] for e in data["mods"]])
        self.assertEqual("avnew.jar", data["mods"][0]["file"])

    def test_paging_stops_at_fifty_mods(self):
        api = FakeModrinth([mod("m%03d" % i) for i in range(250)])
        data = built(api)
        self.assertEqual((50, 50, 250, False), (len(data["mods"]), data["hits_looked_at"], data["hits_total"],
                                                data["fewer_than_50"]))
        self.assertEqual([0], api.searched)

    def test_paging_goes_on_until_the_hits_run_out(self):
        api = FakeModrinth([mod("m%03d" % i, loaders=["neoforge", "fabric"]) for i in range(150)] + [mod("z")])
        data = built(api)
        self.assertEqual((1, 151, True), (len(data["mods"]), data["hits_looked_at"], data["fewer_than_50"]))
        self.assertEqual([0, 100], api.searched)


class DependencyTest(unittest.TestCase):
    def test_what_only_a_mods_own_files_ask_for_is_there_too(self):
        api = FakeModrinth([mod("a"), mod("b")], [mod("lib", version("lib", "old"), version("lib", "new", kind="beta")), mod("far")])
        data = built(api, [says("a", "lib"), says("a", "b"), says("b", "far", versions="26.2")])
        self.assertEqual((["b", "lib"], []), (data["mods"][0]["dependencies"], data["mods"][1]["dependencies"]))
        self.assertEqual(["libvold"], [e["version"] for e in data["dependencies"]])
        self.assertEqual(["libvnew"], [e["version"] for e in built(api, [says("a", "lib", "new")])["dependencies"]])

    def test_a_need_that_no_mod_or_build_answers_to_is_an_error(self):
        api = FakeModrinth([mod("a")], [mod("lib")])
        for row, message in ((says("a", "gone"), "both mods of a-gone"), (says("gone", "lib"), "both mods of gone-lib"),
                             (says("a", "lib", "2"), "lib-slug has no build 2")):
            with self.assertRaisesRegex(corpus.CorpusError, message):
                built(api, [row])

    def test_a_build_that_fabric_has_under_the_same_number_is_not_taken(self):
        fabrics, ours = (version("lib", "2", kind="beta", loaders=[loader]) for loader in ("fabric", "neoforge"))
        fabrics["id"] = "libv2fabric"
        api = FakeModrinth([mod("a")], [mod("lib", version("lib", "1"), fabrics, ours)])
        self.assertEqual("libv2", built(api, [says("a", "lib", "2")])["dependencies"][0]["version"])

    def test_the_pins_have_what_the_table_asks_for(self):
        for row in corpus.check_log.table("corpus-needs.tsv"):
            for minecraft in row["versions"].split(","):
                pinned = {entry["slug"]: entry for entry in corpus.pins(minecraft)}
                needed = pinned[row["needs"]]
                self.assertIn(needed["project"], pinned[row["mod"]]["dependencies"], row["id"])
                self.assertIn(row["build"], ("", needed["version_number"]))

    def test_required_dependencies_are_pinned_transitively(self):
        api = FakeModrinth(
            [mod("a", needs=[need("lib"), need("other", kind="optional"), need("b")]), mod("b", needs=[need("lib")])],
            [mod("lib", version("lib", needs=[need("deep")]), version("lib", "f", loaders=["fabric"])), mod("deep"),
             mod("other")])
        data = built(api)
        self.assertEqual(["a-slug", "b-slug"], slugs(data["mods"]))
        self.assertEqual(["lib-slug", "deep-slug"], slugs(data["dependencies"]))
        self.assertEqual(["b", "lib"], data["mods"][0]["dependencies"])
        self.assertEqual(["deep"], data["dependencies"][0]["dependencies"])
        self.assertTrue(data["dependencies"][0]["fabric"])
        self.assertNotIn("fabric", data["dependencies"][1])

    def test_a_pinned_version_is_used_if_it_fits_wherever_it_is_pinned(self):
        library = mod("lib", version("lib", "old"), version("lib", "new", date="2026-02-01"))
        api = FakeModrinth([mod("a", needs=[need("lib")]), mod("b", needs=[need(pin="libvold")])], [library])
        self.assertEqual(["libvold"], [e["version"] for e in built(api)["dependencies"]])

    def test_a_pinned_version_that_does_not_fit_gives_way_to_the_newest(self):
        library = mod("lib", version("lib", "other", minecraft=["26.2"]), version("lib", "fab", loaders=["fabric"]),
                      version("lib", "new"))
        for pin in ("libvother", "libvfab", "gone"):
            api = FakeModrinth([mod("a", needs=[need("lib", pin=pin)])], [library])
            self.assertEqual(["libvnew"], [e["version"] for e in built(api)["dependencies"]])

    def test_what_cannot_be_had_is_recorded_and_the_mod_kept(self):
        api = FakeModrinth(
            [mod("a", needs=[need("lib"), need("fab"), need(file="outside.jar"), need("deleted")])],
            [mod("lib", minecraft=["26.2"]), mod("fab", loaders=["fabric"])])
        data = built(api)
        self.assertEqual(["a-slug"], slugs(data["mods"]))
        self.assertEqual([], data["dependencies"])
        self.assertEqual([("deleted", "no fitting build"), ("fab-slug", "only Fabric or Quilt builds"),
                          ("lib-slug", "no fitting build"), ("outside.jar", "not on Modrinth")],
                         [(m["dependency"], m["reason"]) for m in data["missing"]])
        self.assertEqual({"a-slug"}, {m["mod"] for m in data["missing"]})

    def test_incompatible_pins_are_recorded(self):
        api = FakeModrinth([
            mod("a", needs=[need("b", kind="incompatible"), need("absent", kind="incompatible")]),
            mod("b", needs=[need("a", kind="incompatible")]),
            mod("c", needs=[need("b", pin="bvolder", kind="incompatible")])])
        self.assertEqual([["a-slug", "b-slug"]], built(api)["incompatible"])


class FileTest(unittest.TestCase):
    def test_a_hostile_file_name_is_refused(self):
        for name in ("../a.jar", "a/b.jar", "a\\b.jar", ".hidden.jar", "a.zip", "a.jar\0.jar"):
            with self.assertRaises(corpus.CorpusError, msg=name):
                built(FakeModrinth([mod("a", file=name, url="https://cdn.modrinth.com/data/x.jar")]))

    def test_a_foreign_host_is_refused(self):
        for url in ("http://cdn.modrinth.com/a.jar", "https://example.com/a.jar", "file:///etc/a.jar",
                    "https://cdn.modrinth.com.example.com/a.jar", "https://cdn.modrinth.com@example.com/a.jar"):
            with self.assertRaises(corpus.CorpusError, msg=url):
                built(FakeModrinth([mod("a", url=url)]))

    def test_the_files_are_written_one_mod_a_line_and_listed_mods_first(self):
        data = built(FakeModrinth([mod("a", needs=[need("lib")]), mod("b")], [mod("lib")]))
        text = corpus.dump(data)
        self.assertEqual(data, json.loads(text))
        self.assertEqual(3, sum(line.startswith('    {"slug"') for line in text.splitlines()))
        with tempfile.TemporaryDirectory() as folder:
            with open(os.path.join(folder, MC + ".json"), "w") as f:
                f.write(text)
            self.assertEqual(["a-slug", "b-slug", "lib-slug"], slugs(corpus.pins(MC, folder)))
            with self.assertRaises(corpus.CorpusError):
                corpus.pins("26.2", folder)


JAR = b"a jar's bytes"


def pinned(**changes):
    item = {"version": "abc123", "file": "a+1.jar", "url": "https://cdn.modrinth.com/data/a%2B1.jar",
            "size": len(JAR), "sha512": hashlib.sha512(JAR).hexdigest()}
    item.update(changes)
    return item


class DownloadTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.cache = folder.name
        self.path = os.path.join(self.cache, "mods", "abc123", "a+1.jar")
        self.requests = []

    def download(self, item, body=JAR):
        def opener(request, timeout):
            self.requests.append(request)
            return io.BytesIO(body)
        return corpus.download(item, self.cache, opener, sleep=lambda seconds: None)

    def files(self):
        return [name for _, _, names in os.walk(self.cache) for name in names]

    def test_a_download_lands_where_pinned_mods_are_and_is_not_repeated(self):
        self.assertEqual(self.path, self.download(pinned()))
        self.download(pinned())
        self.assertEqual(["a+1.jar"], self.files())
        self.assertEqual(1, len(self.requests))
        self.assertEqual("mod-corpus-script/1.0", self.requests[0].get_header("User-agent"))

    def test_a_wrong_hash_or_size_is_refused_and_leaves_no_file(self):
        for body in (b"b jar's bytes", JAR + b"more", JAR[:-1]):
            with self.assertRaises(corpus.CorpusError):
                self.download(pinned(), body)
            self.assertEqual([], self.files())

    def test_a_cached_file_that_changed_is_downloaded_again_or_removed(self):
        self.download(pinned())
        with open(self.path, "wb") as f:
            f.write(b"b jar's bytes")
        with self.assertRaises(corpus.CorpusError):
            self.download(pinned(), b"c jar's bytes")
        self.assertEqual([], self.files())

    def test_nothing_is_asked_for_a_hostile_name_version_or_host(self):
        for item in (pinned(file="../a.jar"), pinned(version=".."), pinned(url="https://example.com/a.jar")):
            with self.assertRaises(corpus.CorpusError):
                self.download(item)
        self.assertEqual(([], []), (self.requests, self.files()))

    def test_a_redirect_off_the_cdn_is_refused(self):
        with self.assertRaises(corpus.CorpusError):
            corpus.OnlyCdn().redirect_request(None, None, 302, "", {}, "https://example.com/a.jar")


class Answer(io.BytesIO):
    def __init__(self, data, remaining="200"):
        super().__init__(json.dumps(data).encode())
        self.headers = {"x-ratelimit-remaining": remaining, "x-ratelimit-reset": "7"}


def refusal(code):
    headers = email.message.Message()
    headers["x-ratelimit-reset"] = "9"
    return urllib.error.HTTPError("u", code, "no", headers, None)


class ApiTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.cache = folder.name
        self.urls, self.waits = [], []

    def api(self, *answers, fresh=False):
        left = list(answers)

        def opener(request, timeout):
            self.urls.append(request.full_url)
            answer = left.pop(0)
            if isinstance(answer, Exception):
                raise answer
            return answer
        return corpus.Api(self.cache, fresh, opener, self.waits.append)

    def test_answers_are_kept_until_asked_for_afresh(self):
        self.assertEqual([1], self.api(Answer([1])).get("/x", ids=["a"], flag=False))
        self.assertEqual([1], self.api().get("/x", ids=["a"], flag=False))
        self.assertEqual([2], self.api(Answer([2]), fresh=True).get("/x", ids=["a"], flag=False))
        self.assertEqual("https://api.modrinth.com/v2/x?flag=false&ids=%5B%22a%22%5D", self.urls[0])

    def test_it_waits_at_the_rate_limit_and_retries_what_may_pass(self):
        api = self.api(refusal(429), refusal(502), OSError("reset"), Answer(1, remaining="0"))
        self.assertEqual(1, api.get("/x"))
        self.assertEqual([10, 2, 4, 8], self.waits)

    def test_a_missing_thing_is_none_and_other_refusals_fail(self):
        self.assertIsNone(self.api(refusal(404)).get("/x"))
        with self.assertRaises(corpus.CorpusError):
            self.api(refusal(400)).get("/y")
        with self.assertRaises(corpus.CorpusError):
            self.api(*[refusal(500)] * 5).get("/z")
        self.assertEqual(7, len(self.urls))


if __name__ == "__main__":
    unittest.main()
