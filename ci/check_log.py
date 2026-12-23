"""Checks a game run against ci/checks.tsv. Each check that applies is a PASS or a FAIL; one FAIL fails the run."""
import glob
import os
import re
import struct
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))


def table(name):
    """A .tsv's rows as dicts; lines starting with # are its documentation."""
    with open(os.path.join(HERE, name), encoding="utf-8") as f:
        lines = [line.rstrip("\n") for line in f if line.strip() and not line.startswith("#")]
    header = lines[0].split("\t")
    rows = []
    for number, line in enumerate(lines[1:], 1):
        cells = line.split("\t")
        if len(cells) > len(header):
            raise ValueError("%s: row %d has %d cells for %d columns" % (name, number, len(cells), len(header)))
        rows.append(dict(zip(header, cells + [""] * (len(header) - len(cells)))))
    ids = [row[header[0]] for row in rows]
    repeated = sorted({i for i in ids if ids.count(i) > 1})
    if repeated:
        raise ValueError("%s: repeated ids %s" % (name, ", ".join(repeated)))
    return rows


def names(spec, value):
    """Whether a list of names ("*", "a b", "* !c") covers a value."""
    words = spec.replace(",", " ").split()
    return "!" + value not in words and ("*" in words or value in words)


def applies(check, minecraft, run):
    return (names(check["versions"], minecraft) and check["side"] in ("*", run["side"])
            and names(check["runs"], run["run"]))


def png_colours(path, limit=4096):
    """How many different pixel values an 8-bit PNG has, up to a limit: a blank or half-drawn frame has few."""
    with open(path, "rb") as f:
        data = f.read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    position, packed, width, height, channels = 8, b"", 0, 0, 0
    while position < len(data):
        length, kind = struct.unpack(">I4s", data[position:position + 8])
        body = data[position + 8:position + 8 + length]
        if kind == b"IHDR":
            width, height, depth, colour = struct.unpack(">IIBB", body[:10])
            if depth != 8 or colour not in (2, 6):
                raise ValueError("only 8-bit RGB and RGBA are read")
            channels = 3 if colour == 2 else 4
        elif kind == b"IDAT":
            packed += body
        position += length + 12
    raw = zlib.decompress(packed)
    stride = width * channels
    previous, seen = bytearray(stride), set()
    for y in range(height):
        start = y * (stride + 1)
        method, line = raw[start], bytearray(raw[start + 1:start + 1 + stride])
        for x in range(stride):
            left = line[x - channels] if x >= channels else 0
            above = previous[x]
            corner = previous[x - channels] if x >= channels else 0
            if method == 1:
                line[x] = (line[x] + left) & 255
            elif method == 2:
                line[x] = (line[x] + above) & 255
            elif method == 3:
                line[x] = (line[x] + (left + above) // 2) & 255
            elif method == 4:
                guess = left + above - corner
                by_left, by_above, by_corner = abs(guess - left), abs(guess - above), abs(guess - corner)
                near = left if by_left <= by_above and by_left <= by_corner else above if by_above <= by_corner else corner
                line[x] = (line[x] + near) & 255
        seen.update(bytes(line[x:x + 3]) for x in range(0, stride, channels))
        if len(seen) >= limit:
            return limit
        previous = line
    return len(seen)


def zip_entries(path):
    """The files of a zip whose contents all match their checksums; none when it is damaged."""
    try:
        with zipfile.ZipFile(path) as archive:
            return archive.namelist() if archive.testzip() is None else []
    except (OSError, zipfile.BadZipFile, zlib.error):
        return []


def lines_of(directory, name):
    """The lines a check reads from a run's folder; host:<file> is that file of the server the run joined."""
    if name.startswith("host:"):
        directory, name = os.path.join(directory, "host"), name[len("host:"):]
    name, _, launch = name.partition("#")
    suffix = "-" + launch if launch else "-1"
    if name == "crash":
        paths = sorted(glob.glob(os.path.join(directory, "crash-reports", "*.txt")))
    elif name == "shot":
        shot = os.path.join(directory, "screenshots", "harness.png")
        return ["colours %d" % png_colours(shot)] if os.path.isfile(shot) else []
    elif name == "zips":
        return ["%s holds %s" % (os.path.relpath(path, directory), entry) for path in
                sorted(glob.glob(os.path.join(directory, "simplebackups", "**", "*.zip"), recursive=True))
                for entry in zip_entries(path)]
    elif name.startswith("config/"):
        paths = [os.path.join(directory, name)]
    else:
        paths = [os.path.join(directory, {"out": "out%s.txt", "status": "status%s.txt",
                                          "report": "report%s.txt"}[name] % suffix)]
    lines = []
    for path in paths:
        if os.path.isfile(path):
            with open(path, encoding="utf-8", errors="replace") as f:
                lines.extend(line.rstrip("\r\n") for line in f)
    return lines


def holds(pattern, lines):
    """Whether lines satisfy a pattern, and the line that decided it."""
    counted = re.match(r"#(\d+) (.*)$", pattern)
    if counted:
        found = [line for line in lines if re.search(counted.group(2), line)]
        return len(found) == int(counted.group(1)), "%d lines match" % len(found)
    negated = pattern.startswith("!")
    regex = re.compile(pattern[1:] if negated else pattern)
    found = next((line for line in lines if regex.search(line)), None)
    return (found is None) == negated, found


def check(minecraft, run, directory, checks=None):
    """Prints each check's result; returns the ids that failed. A run no check applies to fails too."""
    failed, count = [], 0
    for row in checks if checks is not None else table("checks.tsv"):
        if not applies(row, minecraft, run):
            continue
        count += 1
        good, line = holds(row["pattern"], lines_of(directory, row["file"]))
        print("  %s %-24s %s" % ("PASS" if good else "FAIL", row["id"], row["description"]))
        if not good:
            failed.append(row["id"])
            print("       %s: %s%s" % (row["file"], row["pattern"], "\n       found: " + line[:300] if line else ""))
    if not count:
        print("  FAIL no check applies to this run")
        failed.append("no-checks")
    return failed
