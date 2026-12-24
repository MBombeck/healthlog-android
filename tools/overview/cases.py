#!/usr/bin/env python3
"""Collects the JSON texts of the iOS tests, with the types each test file reads.

    cases.py <iOS checkout> <types.txt> <more.json>      writes [{type, source, json}] to stdout

more.json has examples by type for what the tests of iOS read without a text.
"""

import json
import pathlib
import re
import sys

LITERAL = re.compile(r'#*"""\n(.*?)\n\s*"""#*', re.S)
LINE = re.compile(r'#"(\{.*?\}|\[.*?\])"#')
LARGEST = 12_000



def refuse(word):
    raise ValueError(word)  # NaN is no JSON


ios, types = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]).read_text().split()
found, seen = [], set()
for path in sorted((ios / "HealthLogTests").rglob("*.swift")):
    text = path.read_text()
    named = [name for name in types if re.search(rf"\b{re.escape(name)}\b", text)]
    if not named:
        continue
    for literal in LITERAL.findall(text) + LINE.findall(text):
        try:
            value = json.loads(literal, parse_constant=refuse)
            json.dumps(value, allow_nan=False)  # 1e999 is infinite here
        except ValueError:
            continue  # holds a placeholder, or is no JSON
        for part in [value] + ([value["data"]] if isinstance(value, dict) and value.get("data") is not None else []):
            for name in named:
                line = json.dumps(part, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
                if len(line) > LARGEST or (name, line) in seen or not isinstance(part, (dict, list)):
                    continue
                seen.add((name, line))
                found.append({"type": name, "source": path.name, "json": part})
for name, examples in json.loads(pathlib.Path(sys.argv[3]).read_text()).items():
    found += [{"type": name, "source": "more.json", "json": example} for example in examples]
json.dump(found, sys.stdout, ensure_ascii=False)
