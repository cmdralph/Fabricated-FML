#!/usr/bin/env python3
"""Prints the versions a change touches, as a JSON list: ci/touched.py <base commit>.

Only versions that this checkout builds count: those with a folder in their platform's. A file below
<platform>/<version>/, testmods/<version>/ or harness/<version>/ touches that one, any other file of a platform its
versions, documentation none, anything else all.
"""
import json
import os
import re
import subprocess
import sys

import game


def built():
    """The versions this checkout builds, with their platforms."""
    return {version: pins["platform"] for version, pins in game.VERSIONS["versions"].items()
            if os.path.isdir(os.path.join(game.ROOT, pins["platform"], version))}


def touched(files, versions):
    found = set()
    for path in files:
        own = re.match(r"(?:neoforge|forge|harness|testmods)/(\d[^/]*)/", path)
        platform = re.match(r"(neoforge|forge)/", path)
        if own:
            found.add(own.group(1))
        elif platform:
            found.update(version for version, its in versions.items() if its == platform.group(1))
        elif not re.match(r"(docs|work)/|[^/]*\.md$|LICENSE$|NOTICE$", path):
            found.update(versions)
    return [version for version in versions if version in found]


if __name__ == "__main__":
    changed = subprocess.check_output(["git", "diff", "--name-only", sys.argv[1] + "...HEAD"], cwd=game.ROOT, text=True)
    print(json.dumps(touched(changed.splitlines(), built())))
