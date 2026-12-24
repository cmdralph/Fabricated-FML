#!/usr/bin/env python3
"""Picks, pins and downloads the mod corpus: ci/corpus.py pin|fetch|list <minecraft>...

The corpus of a version is the most-downloaded Modrinth mods that have a build of it for its platform and none for
Fabric or Quilt, with what they require, on Modrinth or by ci/corpus-needs.tsv. pin writes ci/corpus/<minecraft>.json, fetch downloads the files it names, and
list prints their paths.
"""
import argparse
import concurrent.futures
import datetime
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_log  # noqa: E402
import game  # noqa: E402

API = "https://api.modrinth.com/v2"
CDN = "cdn.modrinth.com"
AGENT = "mod-corpus-script/1.0"
PINS = os.path.join(game.ROOT, "ci", "corpus")
SIZE = 50
PAGE = 100
FABRIC = {"fabric", "quilt"}
PREFERENCE = {"release": 2, "beta": 1, "alpha": 0}


class CorpusError(Exception):
    pass


class Api:
    """Modrinth's API, within its rate limit and with every answer kept on disk; fresh asks again."""

    def __init__(self, cache, fresh=False, opener=urllib.request.urlopen, sleep=time.sleep, attempts=5):
        self.cache, self.fresh, self.opener, self.sleep, self.attempts = cache, fresh, opener, sleep, attempts
        self.answers = {}

    def get(self, path, **params):
        """The parsed answer, or None for a 404. Lists go as JSON, as Modrinth wants them."""
        query = urllib.parse.urlencode([(key, json.dumps(value) if isinstance(value, (list, bool)) else value)
                                        for key, value in sorted(params.items())])
        url = API + path + ("?" + query if query else "")
        if url not in self.answers:
            saved = os.path.join(self.cache, hashlib.sha256(url.encode()).hexdigest() + ".json")
            if not self.fresh and os.path.isfile(saved):
                with open(saved) as f:
                    self.answers[url] = json.load(f)
            else:
                self.answers[url] = self.ask(url)
                os.makedirs(self.cache, exist_ok=True)
                with open(saved + ".part", "w") as f:
                    json.dump(self.answers[url], f)
                os.replace(saved + ".part", saved)
        return self.answers[url]

    def ask(self, url):
        for attempt in range(self.attempts):
            wait = 2 ** attempt
            try:
                with self.opener(urllib.request.Request(url, headers={"User-Agent": AGENT}), timeout=60) as response:
                    answer = json.loads(response.read().decode())
                    if int(response.headers.get("x-ratelimit-remaining") or 2) < 2:
                        self.sleep(int(response.headers.get("x-ratelimit-reset") or 60) + 1)
                    return answer
            except urllib.error.HTTPError as error:
                if error.code == 404:
                    return None
                if error.code != 429 and error.code < 500:
                    raise CorpusError("%s answers %d" % (url, error.code))
                if error.code == 429:
                    wait = int(error.headers.get("x-ratelimit-reset") or 60) + 1
                failure = error
            except (OSError, ValueError) as error:
                failure = error
            if attempt < self.attempts - 1:
                self.sleep(wait)
        raise CorpusError("No answer from %s: %s" % (url, failure))


def identifier(value):
    """A Modrinth ID, safe to put in a URL or a path."""
    if not isinstance(value, str) or not re.fullmatch(r"[A-Za-z0-9]+", value):
        raise CorpusError("Refusing the ID %r" % value)
    return value


def check_file(name):
    if "/" in name or "\\" in name or "\0" in name or name.startswith(".") or not name.endswith(".jar"):
        raise CorpusError("Refusing the file name %r" % name)


def check_url(url):
    parts = urllib.parse.urlsplit(url)
    if parts.scheme != "https" or parts.netloc != CDN:
        raise CorpusError("Refusing to download from %r: only https://%s" % (url, CDN))


def project_versions(api, project, minecraft):
    answer = api.get("/project/%s/version" % identifier(project), game_versions=[minecraft], include_changelog=False)
    return answer or []


def fits(version, minecraft, loader):
    return minecraft in version["game_versions"] and loader in version["loaders"]


def newest(versions, minecraft, loader):
    """The newest release that fits, else the newest beta, else the newest alpha; None if nothing fits."""
    return max((v for v in versions if fits(v, minecraft, loader)), default=None,
               key=lambda v: (PREFERENCE.get(v["version_type"], -1), v["date_published"], v["id"]))


def has_fabric(versions, minecraft):
    return any(minecraft in v["game_versions"] and FABRIC.intersection(v["loaders"]) for v in versions)


def pick(api, minecraft, loader):
    """(the chosen version of each corpus mod, hits looked at, hits there are)."""
    facets = [["categories:" + loader], ["versions:" + minecraft], ["project_type:mod"]]
    picked, seen, looked, offset = [], set(), 0, 0
    while True:
        page = api.get("/search", facets=facets, index="downloads", offset=offset, limit=PAGE)
        for hit in page["hits"]:
            looked += 1
            if hit["project_type"] != "mod" or hit["project_id"] in seen:
                continue
            seen.add(hit["project_id"])
            # The search's loaders cover every Minecraft version, so only the version list tells.
            versions = project_versions(api, hit["project_id"], minecraft)
            version = newest(versions, minecraft, loader)
            if version and not has_fabric(versions, minecraft):
                picked.append(version)
                if len(picked) == SIZE:
                    return picked, looked, page["total_hits"]
        offset += PAGE
        if not page["hits"] or offset >= page["total_hits"]:
            return picked, looked, page["total_hits"]


def unlisted(api, minecraft, loader):
    """What mods need and Modrinth doesn't say, from corpus-needs.tsv: dependencies as Modrinth has them, by project."""
    found = {}
    for row in check_log.table("corpus-needs.tsv"):
        if not check_log.names(row["versions"], minecraft):
            continue
        mod, needed = (api.get("/project/" + row[column]) for column in ("mod", "needs"))
        if not mod or not needed:
            raise CorpusError("corpus-needs.tsv: Modrinth doesn't know both mods of %s" % row["id"])
        builds = [v["id"] for v in project_versions(api, needed["id"], minecraft)
                  if v["version_number"] == row["build"] and fits(v, minecraft, loader)]
        if row["build"] and not builds:
            raise CorpusError("corpus-needs.tsv: %s has no build %s for %s" % (row["needs"], row["build"], minecraft))
        found.setdefault(mod["id"], []).append({"project_id": needed["id"], "version_id": next(iter(builds), None),
                                                "dependency_type": "required"})
    return found


def resolve(api, mods, minecraft, loader, unlisted=None, rounds=10):
    """What the mods require, transitively; unlisted has what isn't in their versions, by project.

    Returns (versions of the dependencies by project, projects each version requires by version ID, and what cannot be
    had as (requiring project, dependency project or None, file or version name, reason)).
    """
    taken = {version["project_id"] for version in mods}
    pins = {}
    # A pin counts wherever it is found in the tree, so walk again until no choice adds or drops one.
    for _ in range(rounds):
        chosen, requires, missing, found_pins = {}, {}, [], {}
        queue = list(mods)
        for version in queue:
            needs = requires.setdefault(version["id"], set())
            for dependency in version["dependencies"] + (unlisted or {}).get(version["project_id"], []):
                if dependency["dependency_type"] != "required":
                    continue
                wanted = dependency.get("version_id")
                pinned = api.get("/version/%s" % identifier(wanted)) if wanted else None
                project = dependency.get("project_id") or (pinned and pinned["project_id"])
                if not project:
                    name = dependency.get("file_name") or wanted or "unnamed"
                    missing.append((version["project_id"], None, name, "not on Modrinth"))
                    continue
                needs.add(project)
                if pinned and pinned["project_id"] == project and fits(pinned, minecraft, loader):
                    found_pins.setdefault(project, {})[pinned["id"]] = pinned
                if project in taken or project in chosen:
                    continue
                candidates = list(pins[project].values()) if project in pins else None
                versions = candidates or project_versions(api, project, minecraft)
                found = newest(versions, minecraft, loader)
                if found:
                    chosen[project] = found
                    queue.append(found)
                else:
                    reason = "only Fabric or Quilt builds" if has_fabric(versions, minecraft) else "no fitting build"
                    missing.append((version["project_id"], project, None, reason))
        if found_pins == pins:
            return chosen, requires, missing
        pins = found_pins
    raise CorpusError("The pinned dependencies of %s never settle" % minecraft)


def projects(api, ids):
    ids = sorted(identifier(i) for i in ids)
    found = {}
    for start in range(0, len(ids), PAGE):
        found.update((p["id"], p) for p in api.get("/projects", ids=ids[start:start + PAGE]))
    return found


def entry(project, version, requires):
    files = version["files"]
    if not files:
        raise CorpusError("%s %s has no file" % (project["slug"], version["version_number"]))
    primary = next((f for f in files if f["primary"]), files[0])
    check_file(primary["filename"])
    check_url(primary["url"])
    return {"slug": project["slug"], "project": project["id"], "version": identifier(version["id"]),
            "version_number": version["version_number"], "file": primary["filename"], "url": primary["url"],
            "sha512": primary["hashes"]["sha512"], "size": primary["size"], "downloads": project["downloads"],
            "client_side": project["client_side"], "server_side": project["server_side"],
            "license": project["license"]["id"], "categories": project["categories"],
            "dependencies": sorted(requires)}


def incompatibilities(versions, slugs):
    """Pairs of pinned mods of which one says it cannot run with the other's pinned version."""
    owners = {version["id"]: project for project, version in versions.items()}
    pairs = set()
    for project, version in versions.items():
        for dependency in version["dependencies"]:
            if dependency["dependency_type"] != "incompatible":
                continue
            wanted = dependency.get("version_id")
            other = dependency.get("project_id") or owners.get(wanted)
            if other != project and other in versions and wanted in (None, versions[other]["id"]):
                pairs.add(tuple(sorted((slugs[project], slugs[other]))))
    return [list(pair) for pair in sorted(pairs)]


def build(api, minecraft, date):
    loader = game.VERSIONS["versions"][minecraft]["platform"]
    mods, looked, total = pick(api, minecraft, loader)
    dependencies, requires, missing = resolve(api, mods, minecraft, loader, unlisted(api, minecraft, loader))
    versions = {version["project_id"]: version for version in mods}
    versions.update(dependencies)
    known = projects(api, set(versions) | {m[1] for m in missing if m[1]})
    gone = sorted(set(versions) - set(known))
    if gone:
        raise CorpusError("Modrinth has versions of projects it does not list: %s" % ", ".join(gone))
    slugs = {key: project["slug"] for key, project in known.items()}

    def entries(chosen):
        found = [entry(known[v["project_id"]], v, requires[v["id"]]) for v in chosen]
        return sorted(found, key=lambda e: (-e["downloads"], e["slug"]))

    pinned = entries(dependencies.values())
    for item in pinned:
        if has_fabric(project_versions(api, item["project"], minecraft), minecraft):
            item["fabric"] = True
    lost = {(slugs[by], slugs.get(project, project) or name, reason) for by, project, name, reason in missing}
    return {"minecraft": minecraft, "loader": loader, "date": date, "hits_looked_at": looked, "hits_total": total,
            "fewer_than_50": len(mods) < SIZE, "mods": entries(mods), "dependencies": pinned,
            "missing": [{"mod": by, "dependency": name, "reason": reason} for by, name, reason in sorted(lost)],
            "incompatible": incompatibilities(versions, slugs)}


def dump(data):
    """JSON with each mod on a line of its own."""
    fields = []
    for key, value in data.items():
        if isinstance(value, list) and value:
            text = "[\n%s\n  ]" % ",\n".join("    " + json.dumps(item) for item in value)
        else:
            text = json.dumps(value)
        fields.append("  %s: %s" % (json.dumps(key), text))
    return "{\n%s\n}\n" % ",\n".join(fields)


def pins(minecraft, directory=PINS):
    """The pinned entries of a version, mods first, then dependencies."""
    path = os.path.join(directory, minecraft + ".json")
    if not os.path.isfile(path):
        raise CorpusError("No %s: make it first with ci/corpus.py pin %s" % (path, minecraft))
    with open(path) as f:
        data = json.load(f)
    return data["mods"] + data["dependencies"]


def mod_path(item, cache):
    """Where a pinned file goes: the layout smoke.pinned_mod uses."""
    check_file(item["file"])
    return os.path.join(cache, "mods", identifier(item["version"]), item["file"])


class OnlyCdn(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, url):
        check_url(url)
        return super().redirect_request(request, fp, code, message, headers, url)


def matches(path, item):
    if os.path.getsize(path) != item["size"]:
        return False
    digest = hashlib.sha512()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest() == item["sha512"]


def download(item, cache, opener=None, sleep=time.sleep, attempts=4):
    """Puts a pinned file in the cache; game.fetch knows only SHA-1. A file that is wrong does not stay."""
    path = mod_path(item, cache)
    check_url(item["url"])
    if os.path.isfile(path):
        if matches(path, item):
            return path
        os.remove(path)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    opener = opener or urllib.request.build_opener(OnlyCdn).open
    part = "%s.%d.part" % (path, os.getpid())
    for attempt in range(attempts):
        try:
            request = urllib.request.Request(item["url"], headers={"User-Agent": AGENT})
            size = 0
            with opener(request, timeout=60) as response, open(part, "wb") as out:
                for block in iter(lambda: response.read(1 << 20), b""):
                    size += len(block)
                    if size > item["size"]:
                        raise CorpusError("it is larger than pinned")
                    out.write(block)
            if not matches(part, item):
                raise CorpusError("it has the wrong SHA-512")
            os.replace(part, path)
            return path
        except (OSError, CorpusError) as error:
            if attempt == attempts - 1:
                raise CorpusError("Could not download %s: %s" % (item["url"], error))
            sleep(1 + 2 * attempt)
        finally:
            if os.path.exists(part):
                os.remove(part)
    return path


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("command", choices=("pin", "fetch", "list"))
    parser.add_argument("minecraft", nargs="+", choices=list(game.VERSIONS["versions"]))
    parser.add_argument("--date", default=datetime.date.today().isoformat(), help="the date pin records")
    parser.add_argument("--fresh", action="store_true", help="ask Modrinth again instead of using kept answers")
    options = parser.parse_args(argv)
    try:
        api = Api(os.path.join(game.CACHE, "corpus-api"), options.fresh)
        for minecraft in options.minecraft:
            if options.command == "pin":
                data = build(api, minecraft, options.date)
                os.makedirs(PINS, exist_ok=True)
                with open(os.path.join(PINS, minecraft + ".json"), "w") as f:
                    f.write(dump(data))
                print("%s: %d mods from %d of %d hits, %d dependencies, %d missing, %.0f MB" % (
                    minecraft, len(data["mods"]), data["hits_looked_at"], data["hits_total"],
                    len(data["dependencies"]), len(data["missing"]),
                    sum(e["size"] for e in data["mods"] + data["dependencies"]) / 1e6))
            elif options.command == "fetch":
                items = {mod_path(item, game.CACHE): item for item in pins(minecraft)}
                with concurrent.futures.ThreadPoolExecutor(8) as pool:
                    list(pool.map(lambda item: download(item, game.CACHE), items.values()))
                print("%s: %d files" % (minecraft, len(items)))
            else:
                for item in pins(minecraft):
                    print(mod_path(item, game.CACHE))
    except CorpusError as error:
        print("corpus: %s" % error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
