"""Installs Minecraft with Fabric (or the real NeoForge/Forge, as the reference) into .cache/ and builds its launch command.

Every file comes from Mojang's, Fabric's or the platform's own servers and is checked against the hash they publish,
where they publish one. Nothing here ships: players install Fabric themselves.
"""
import concurrent.futures
import hashlib
import json
import os
import platform as host
import re
import shutil
import subprocess
import time
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.environ.get("FFML_CACHE") or os.path.join(ROOT, ".cache")
VERSIONS = json.load(open(os.path.join(ROOT, "ci", "versions.json")))
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
FABRIC_META = "https://meta.fabricmc.net/v2/versions/loader"
FABRIC_MAVEN = "https://maven.fabricmc.net/"
ASSETS = "https://resources.download.minecraft.net/"
MAVENS = {
    "neoforge": "https://maven.neoforged.net/releases/net/neoforged/neoforge/{v}/neoforge-{v}-installer.jar",
    "forge": "https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-{v}/forge-1.20.1-{v}-installer.jar",
}


class GameError(Exception):
    pass


def java(version):
    """The java executable for a major version: FFML_JAVA_<n>, Homebrew's, or CI's JAVA_HOME_<n>_X64."""
    homes = [os.environ.get("FFML_JAVA_%d" % version), os.environ.get("JAVA_HOME_%d_X64" % version),
             "/opt/homebrew/opt/openjdk@%d/libexec/openjdk.jdk/Contents/Home" % version]
    for home in homes:
        if home and os.path.isfile(os.path.join(home, "bin", "java")):
            return os.path.join(home, "bin", "java")
    raise GameError("No Java %d found: set FFML_JAVA_%d to its home" % (version, version))


def sha1(path):
    digest = hashlib.sha1()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def fetch(url, path, expected=None, attempts=4):
    """Downloads url to path unless it is there already; expected is a SHA-1."""
    if os.path.isfile(path) and (expected is None or os.path.getsize(path) and sha1(path) == expected):
        return path
    os.makedirs(os.path.dirname(path), exist_ok=True)
    part = "%s.%d.part" % (path, os.getpid())
    for attempt in range(attempts):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "fabricated-fml-ci"})
            with urllib.request.urlopen(request, timeout=60) as response, open(part, "wb") as out:
                for block in iter(lambda: response.read(1 << 20), b""):
                    out.write(block)
            if expected and sha1(part) != expected:
                raise GameError("%s has the wrong SHA-1" % url)
            os.replace(part, path)
            return path
        except (OSError, GameError) as error:
            if attempt == attempts - 1:
                raise GameError("Could not download %s: %s" % (url, error))
            time.sleep(1 + 2 * attempt)
    return path


def fetch_json(url, path, expected=None):
    with open(fetch(url, path, expected)) as f:
        return json.load(f)


def fetch_all(items):
    with concurrent.futures.ThreadPoolExecutor(16) as pool:
        list(pool.map(lambda item: fetch(*item), items))


def vanilla(minecraft):
    path = os.path.join(CACHE, "meta", "vanilla-%s.json" % minecraft)
    if not os.path.isfile(path):
        manifest = os.path.join(CACHE, "meta", "manifest.json")
        if os.path.isfile(manifest):
            os.remove(manifest)
        entry = [v for v in fetch_json(MANIFEST, manifest)["versions"] if v["id"] == minecraft]
        if not entry:
            raise GameError("Mojang lists no version %s" % minecraft)
        return fetch_json(entry[0]["url"], path, entry[0]["sha1"])
    return json.load(open(path))


def game_jar(minecraft, side):
    """Mojang's jar of a side; the server's is the bundler, as players run it."""
    download = vanilla(minecraft)["downloads"][side]
    return fetch(download["url"], os.path.join(CACHE, "versions", minecraft, side + ".jar"), download["sha1"])


def allowed(rules, features=()):
    if not rules:
        return True
    verdict = False
    os_name = {"Darwin": "osx", "Windows": "windows"}.get(host.system(), "linux")
    arch = {"arm64": "arm64", "aarch64": "arm64"}.get(host.machine(), "x86_64")
    for rule in rules:
        system = rule.get("os", {})
        matches = system.get("name", os_name) == os_name and system.get("arch", arch) == arch
        matches = matches and all((name in features) == wanted for name, wanted in rule.get("features", {}).items())
        if matches:
            verdict = rule["action"] == "allow"
    return verdict


def maven_path(name):
    name, _, extension = name.partition("@")
    parts = name.split(":")
    group, artifact, version = parts[:3]
    classifier = "-" + parts[3] if len(parts) > 3 else ""
    return "%s/%s/%s/%s-%s%s.%s" % (group.replace(".", "/"), artifact, version, artifact, version, classifier,
                                    extension or "jar")


def libraries(profile, root):
    """Class path entries of a profile's libraries in order, with the downloads they still need."""
    entries, downloads = [], []
    for library in profile["libraries"]:
        if not allowed(library.get("rules")):
            continue
        artifact = library.get("downloads", {}).get("artifact")
        if artifact:
            path = os.path.join(root, artifact["path"])
            if artifact.get("url"):
                downloads.append((artifact["url"], path, artifact["sha1"]))
        else:
            relative = maven_path(library["name"])
            path = os.path.join(root, relative)
            downloads.append((library.get("url", FABRIC_MAVEN) + relative, path, library.get("sha1")))
        entries.append((library["name"], path))
    return entries, downloads


def merge_class_path(first, second):
    """The loader's libraries win over the game's of the same artifact, as launchers do it."""
    def key(name):
        parts = name.partition("@")[0].split(":")
        return tuple(parts[:2] + parts[3:])
    taken = {key(name) for name, _ in first}
    return [path for _, path in first] + [path for name, path in second if key(name) not in taken]


def arguments(items, features):
    for item in items:
        if isinstance(item, str):
            yield item
        elif allowed(item.get("rules"), features):
            value = item["value"]
            for one in [value] if isinstance(value, str) else value:
                yield one


def install_assets(game):
    index = game["assetIndex"]
    path = os.path.join(CACHE, "assets", "indexes", index["id"] + ".json")
    objects = fetch_json(index["url"], path, index["sha1"])["objects"]
    wanted = []
    for item in objects.values():
        value = item["hash"]
        target = os.path.join(CACHE, "assets", "objects", value[:2], value)
        # A size check: hashing thousands of files on every launch costs more than it finds.
        if not os.path.isfile(target) or os.path.getsize(target) != item["size"]:
            wanted.append((ASSETS + value[:2] + "/" + value, target, value))
    fetch_all({item[1]: item for item in wanted}.values())


def fabric_profile(minecraft, loader, kind):
    path = os.path.join(CACHE, "meta", "fabric-%s-%s-%s.json" % (minecraft, loader, kind))
    return fetch_json("%s/%s/%s/%s/json" % (FABRIC_META, minecraft, loader, kind), path)


def fabric_api(minecraft, version=None):
    version = version or VERSIONS["versions"][minecraft]["fabric_api"]
    name = "fabric-api-%s.jar" % version
    base = "%snet/fabricmc/fabric-api/fabric-api/%s/%s" % (FABRIC_MAVEN, version, name)
    path = os.path.join(CACHE, "mods", name)
    checksum = fetch(base + ".sha1", path + ".sha1")
    return fetch(base, path, open(checksum).read().strip())


def fabric_server(minecraft, loader, directory, jvm):
    profile = fabric_profile(minecraft, loader, "server")
    entries, downloads = libraries(profile, os.path.join(CACHE, "libraries"))
    fetch_all(downloads)
    return ([java(VERSIONS["versions"][minecraft]["java"])] + jvm
            + ["-Dfabric.gameJarPath=" + game_jar(minecraft, "server"),
               "-cp", os.pathsep.join(path for _, path in entries), profile["mainClass"], "nogui"])


def named_game(minecraft, profile):
    """The client's jar under the name launchers give it. Forge's loader leaves out the jar of that name, and no other."""
    path = os.path.join(CACHE, "versions", minecraft, profile + ".jar")
    original = game_jar(minecraft, "client")
    if not os.path.isfile(path) or os.path.getsize(path) != os.path.getsize(original):
        part = path + ".part"
        shutil.copyfile(original, part)
        os.replace(part, path)
    return path


def client_command(minecraft, profile, root, directory, jvm, world, server=None):
    """The command of a client whose profile inherits from Mojang's, offline and as a player named Harness.

    It opens the world, or joins the server at host:port, or with neither stays in the menus.
    """
    game = vanilla(minecraft)
    first, downloads = libraries(profile, root)
    second, more = libraries(game, root)
    fetch_all({item[1]: item for item in downloads + more}.values())
    install_assets(game)
    class_path = merge_class_path(first, second)
    if "neoforge" not in profile["id"]:
        # NeoForge's loader finds the game in the libraries folder; the other loaders take it from the class path.
        class_path.append(named_game(minecraft, profile["id"]))
    values = {
        "auth_player_name": "Harness", "version_name": profile["id"], "game_directory": directory,
        "assets_root": os.path.join(CACHE, "assets"), "assets_index_name": game["assetIndex"]["id"],
        "auth_uuid": "00000000000000000000000000000001", "auth_access_token": "0", "clientid": "0", "auth_xuid": "0",
        "user_type": "legacy", "version_type": "release", "resolution_width": "854", "resolution_height": "480",
        "quickPlayPath": os.path.join(directory, "quickplay.json"), "quickPlaySingleplayer": world or "",
        "quickPlayMultiplayer": server or "",
        "natives_directory": os.path.join(directory, "natives"), "launcher_name": "fabricated-fml-ci",
        "launcher_version": "1", "classpath": os.pathsep.join(class_path), "library_directory": root,
        "classpath_separator": os.pathsep, "user_properties": "{}",
    }
    features = {"has_custom_resolution"} | ({"is_quick_play_singleplayer"} if world else set())
    features |= {"is_quick_play_multiplayer"} if server else set()

    def fill(text):
        return re.sub(r"\$\{(\w+)\}", lambda m: values.get(m.group(1), m.group(0)), text)

    def gather(kind):
        items = game["arguments"].get(kind, []) + profile.get("arguments", {}).get(kind, [])
        return [fill(argument) for argument in arguments(items, features)]
    return ([java(VERSIONS["versions"][minecraft]["java"])] + jvm + gather("jvm") + [profile["mainClass"]]
            + gather("game"))


def fabric_client(minecraft, loader, directory, jvm, world=None, server=None):
    profile = fabric_profile(minecraft, loader, "profile")
    return client_command(minecraft, profile, os.path.join(CACHE, "libraries"), directory, jvm, world, server)


def platform_install(minecraft, side):
    """Installs the real NeoForge or Forge once per version and side, with its own installer; returns the folder."""
    pins = VERSIONS["versions"][minecraft]
    version = pins["platform_version"]
    folder = os.path.join(CACHE, "platform", "%s-%s-%s" % (pins["platform"], version, side))
    done = os.path.join(folder, ".installed")
    if not os.path.isfile(done):
        os.makedirs(folder, exist_ok=True)
        jar = fetch(MAVENS[pins["platform"]].format(v=version), os.path.join(CACHE, "installers",
                                                                               "%s-%s.jar" % (pins["platform"], version)))
        with open(os.path.join(folder, "launcher_profiles.json"), "w") as f:
            f.write('{"profiles":{}}')
        option = "--installClient" if side == "client" else "--installServer"
        with open(os.path.join(folder, "installer.log"), "w") as log:
            code = subprocess.call([java(pins["java"]), "-jar", jar, option, folder], cwd=folder, stdout=log,
                                   stderr=subprocess.STDOUT)
        if code != 0:
            raise GameError("The %s installer failed: see %s/installer.log" % (pins["platform"], folder))
        open(done, "w").close()
    return folder


def platform_server(minecraft, directory, jvm):
    folder = platform_install(minecraft, "server")
    args = []
    for root, _, files in os.walk(os.path.join(folder, "libraries")):
        if "unix_args.txt" in files and VERSIONS["versions"][minecraft]["platform_version"] in root:
            args = open(os.path.join(root, "unix_args.txt")).read().split()
    if not args:
        raise GameError("The installed server has no unix_args.txt")
    # The installer writes paths relative to the server's folder; the run has a folder of its own.
    link = os.path.join(directory, "libraries")
    if not os.path.lexists(link):
        os.symlink(os.path.join(folder, "libraries"), link)
    return [java(VERSIONS["versions"][minecraft]["java"])] + jvm + args + ["nogui"]


def platform_client(minecraft, directory, jvm, world=None, server=None):
    folder = platform_install(minecraft, "client")
    vanilla_id = {minecraft}
    for name in os.listdir(os.path.join(folder, "versions")):
        path = os.path.join(folder, "versions", name, name + ".json")
        if name not in vanilla_id and os.path.isfile(path):
            profile = json.load(open(path))
            return client_command(minecraft, profile, os.path.join(folder, "libraries"), directory, jvm, world, server)
    raise GameError("The installer left no client profile")


def unbundled_server(minecraft):
    """The server's own classes, taken out of Mojang's bundler jar (1.18 and later)."""
    target = os.path.join(CACHE, "versions", minecraft, "server-classes.jar")
    if not os.path.isfile(target):
        with zipfile.ZipFile(game_jar(minecraft, "server")) as bundle:
            line = bundle.read("META-INF/versions.list").decode().split("\n")[0].split("\t")
            data = bundle.read("META-INF/versions/" + line[2])
        if hashlib.sha256(data).hexdigest() != line[0]:
            raise GameError("The bundled server's hash is wrong")
        with open(target + ".part", "wb") as out:
            out.write(data)
        os.replace(target + ".part", target)
    return target
