#!/usr/bin/env python3
"""Prints what the fixture world is asked: every path the iOS source names, then the lines of questions.txt.

    questions.py <iOS checkout>
"""

import pathlib
import re
import sys

here, found = pathlib.Path(__file__).resolve().parent, set()
for folder in ("Repositories", "Services", "Stores"):
    for path in (pathlib.Path(sys.argv[1]) / "HealthLog" / folder).rglob("*.swift"):
        for literal in re.findall(r'"(/api/(?:[^"\\]|\\\([^"]*?\))+)"', path.read_text(encoding="utf-8")):
            found.add(re.sub(r"\\\((?:[^()]|\([^()]*\))*\)", "{id}", literal).rstrip("/"))
# "{id}" can only stand for the rows of a list, and "..." is a comment.
print("\n".join(sorted(p for p in found if re.fullmatch(r"/api(/(\{id\}|[\w-]+))+", p) and "/{id}" != p[4:9])))
print((here / "questions.txt").read_text(encoding="utf-8"))
