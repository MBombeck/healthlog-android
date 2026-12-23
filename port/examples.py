#!/usr/bin/env python3
"""Keeps the Kotlin in PORTING.md equal to the code that compiles and is tested.

A block in PORTING.md starts with a comment naming a file and a region:

    <!-- example: path/to/File.kt#region -->

`examples.py` rewrites the blocks, `examples.py --check` only reports.
"""

import pathlib
import re
import sys
import textwrap

ROOT = pathlib.Path(__file__).resolve().parent.parent
RULEBOOK = ROOT / "PORTING.md"
BLOCK = re.compile(r"<!-- example: (?P<path>[^#\s]+)#(?P<region>[\w-]+) -->\n```kotlin\n(?P<code>.*?)\n?```", re.S)


def region(text, name):
    lines, depth, taken = text.split("\n"), 0, []
    for line in lines:
        start = re.match(r"\s*// region (\S+)", line)
        if depth == 0:
            depth = int(bool(start) and start[1] == name)
        elif start:
            depth += 1
        elif re.match(r"\s*// endregion", line):
            depth -= 1
            if depth == 0:
                return textwrap.dedent("\n".join(taken))
        else:
            taken.append(line)
    raise KeyError(name)


def render(text):
    def replace(match):
        code = region((ROOT / match["path"]).read_text(), match["region"])
        return f"<!-- example: {match['path']}#{match['region']} -->\n```kotlin\n{code}\n```"

    return BLOCK.sub(replace, text)


def outdated():
    text = RULEBOOK.read_text()
    fresh = render(text)
    if fresh == text:
        return []
    return [f"{m['path']}#{m['region']}" for m, n in zip(BLOCK.finditer(text), BLOCK.finditer(fresh)) if m["code"] != n["code"]]


if __name__ == "__main__":
    if "--check" in sys.argv:
        stale = outdated()
        print("\n".join(f"PORTING.md differs from {name}; run port/examples.py" for name in stale) or "PORTING.md matches its examples")
        sys.exit(bool(stale))
    RULEBOOK.write_text(render(RULEBOOK.read_text()))
