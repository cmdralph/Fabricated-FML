#!/usr/bin/env python3
"""Prints the NeoForge versions a change touches, as a JSON list: ci/touched.py <base commit>.

A file below neoforge/<version>/ or harness/<version>/ touches that one, documentation none, anything else all.
"""
import json
import re
import subprocess
import sys

import game


def touched(files):
    versions = [v for v, pins in game.VERSIONS["versions"].items() if pins["platform"] == "neoforge"]
    found = set()
    for path in files:
        own = re.match(r"(?:neoforge|harness)/(\d[^/]*)/", path)
        if own:
            found.add(own.group(1))
        elif not re.match(r"(docs|work)/|[^/]*\.md$|LICENSE$|NOTICE$", path):
            found.update(versions)
    return [v for v in versions if v in found]


if __name__ == "__main__":
    changed = subprocess.check_output(["git", "diff", "--name-only", sys.argv[1] + "...HEAD"], cwd=game.ROOT, text=True)
    print(json.dumps(touched(changed.splitlines())))
