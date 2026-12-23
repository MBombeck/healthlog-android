#!/usr/bin/env python3
"""Holds every capture against the one somebody looked at.

    accepted.py check [DIR]     what CI runs after the tests: names every text, control and place that changed
    accepted.py accept [DIR]    the captures below DIR are the new state. Look at the pictures first

DIR holds the `build/outputs/captures` of the modules: this checkout after a
test run, or the unpacked "captures-..." artifacts of a CI run. port/accepted has one
file per capture with what its tree says: place and size in dp, then identifier,
role, texts and states, for each of the four variants. A picture is not compared,
the tree says what moved, and it reads in a pull request.
"""

import collections
import json
import pathlib
import re
import sys

ACCEPTED = pathlib.Path(__file__).resolve().parent / "accepted"
# These hold one moment of a movement, or test the capture itself.
MOVING = re.compile(r"(motion|reduced|keyboard|example|harness|sheet-test|add-medication-test)")
# A place may round differently on another machine.
TOLERANCE = 1.5
FRAME = ("x", "y", "width", "height")


def line(element):
    frame = element.get("frame") or {}
    place = " ".join(str(round(frame.get(key, 0))) for key in FRAME)
    rest = [f"{key}={value}" for key, value in element.items() if key != "frame" and value not in (None, False, "", [])]
    return place + "\t" + " ".join(rest).replace("\t", " ").replace("\n", "\\n")


def read_captures(root):
    """{capture: {variant: [line]}}"""
    found = collections.defaultdict(dict)
    for path in sorted(pathlib.Path(root).glob("**/captures/*/*.json")):
        if MOVING.match(path.parent.name):
            continue
        screen = json.loads(path.read_text())
        found[path.parent.name][path.stem] = [line(e) for part in ("elements", "texts") for e in screen[part]]
    return found


def written(variants):
    return "".join(f"# {variant}\n" + "".join(f"{row}\n" for row in rows) for variant, rows in sorted(variants.items()))


def parsed(text):
    variants, rows = {}, []
    for row in text.splitlines():
        if row.startswith("# "):
            rows = variants[row[2:]] = []
        else:
            rows.append(row)
    return variants


def differences(before, now):
    """What is gone, what is new, and what moved further than the tolerance."""
    out, places = [], collections.defaultdict(list)
    for row in before:
        place, _, words = row.partition("\t")
        places[words].append(tuple(map(int, place.split())))
    for row in now:
        place, _, words = row.partition("\t")
        here = tuple(map(int, place.split()))
        if not places.get(words):
            out.append(f"+ {words}  at {place}")
            continue
        # The nearest of several with the same words.
        old = min(places[words], key=lambda p: sum(abs(a - b) for a, b in zip(p, here)))
        places[words].remove(old)
        if any(abs(a - b) > TOLERANCE for a, b in zip(old, here)):
            out.append(f"~ {words}  {' '.join(map(str, old))} -> {place}")
    return out + [f"- {words}  at {' '.join(map(str, p))}" for words, rest in places.items() for p in rest]


def check(root, accepted=ACCEPTED):
    captures, problems = read_captures(root), []
    files = {path.stem: parsed(path.read_text()) for path in accepted.glob("*.tsv")}
    for name in sorted(files.keys() - captures.keys()):
        problems.append(f"{name}: accepted, but no longer captured")
    for name, variants in sorted(captures.items()):
        if name not in files:
            problems.append(f"{name}: nobody has accepted it")
            continue
        for variant in sorted(variants.keys() | files[name].keys()):
            found = differences(files[name].get(variant, []), variants.get(variant, []))
            if found:
                more = [f"    and {len(found) - 12} more"] if len(found) > 12 else []
                problems.append(f"{name}/{variant}:\n" + "\n".join([*(f"    {row[:220]}" for row in found[:12]), *more]))
    return problems


def accept(root, accepted=ACCEPTED):
    captures = read_captures(root)
    if not captures:
        sys.exit(f"no captures below {root}")
    accepted.mkdir(exist_ok=True)
    for path in accepted.glob("*.tsv"):
        if path.stem not in captures:
            path.unlink()
    for name, variants in captures.items():
        (accepted / f"{name}.tsv").write_text(written(variants))
    return len(captures)


if __name__ == "__main__":
    if len(sys.argv) not in (2, 3) or sys.argv[1] not in ("check", "accept"):
        sys.exit(__doc__)
    folder = sys.argv[2] if len(sys.argv) == 3 else ACCEPTED.parent.parent
    if sys.argv[1] == "accept":
        print(f"{accept(folder)} captures accepted")
    else:
        found = check(folder)
        print("\n".join(found))
        print(f"{len(found)} capture(s) differ from the accepted ones. Look at the artifact, then: accepted.py accept DIR" if found else "every capture is as accepted")
        sys.exit(bool(found))
