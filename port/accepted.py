#!/usr/bin/env python3
"""Holds every capture against the one somebody looked at.

    accepted.py check [DIR] [--partly]    what CI runs after the tests: names every text, control and place that
                                          changed. A run that drew only a part says so with --partly
    accepted.py accept [DIR]              the captures below DIR are the new state. Look at the pictures first

DIR holds the `build/outputs/captures` of the modules: this checkout after a
test run, or the unpacked "captures-..." artifacts of a CI run. port/accepted has one
file per capture with what its tree says: place and size in dp, then identifier,
role, texts and states, for each of the four variants. A picture is not compared,
the tree says what moved, and it reads in a pull request. `accept` leaves the
variants and captures alone that DIR does not hold; the file of a capture that
is gone is deleted by hand.
"""

import collections
import json
import pathlib
import re
import sys

ACCEPTED = pathlib.Path(__file__).resolve().parent / "accepted"
# These hold one moment of a movement, or test the capture itself.
MOVING = re.compile(r"(motion|reduced|keyboard|example|harness|sheet-test|add-medication-test)")
LOADING = re.compile(r"(^|\.)(loading|skeleton)(\.|$)")
# A place may round differently on another machine.
TOLERANCE = 1.5
FRAME = ("x", "y", "width", "height")
# The place is compared by itself, the style of a text by expected.py with the Swift source.
NOT_COMPARED = {"frame", "size", "weight", "color"}


def line(element):
    frame = element.get("frame") or {}
    place = " ".join(str(round(frame.get(key, 0))) for key in FRAME)
    rest = [f"{key}={value}" for key, value in element.items() if key not in NOT_COMPARED and value not in (None, False, "", [])]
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


def squeezed(root):
    """A text in four lines or more that has no room for two letters beside each other: something next to it took the width."""
    problems = []
    for path in sorted(pathlib.Path(root).glob("**/captures/*/*.json")):
        if MOVING.match(path.parent.name):
            continue
        screen = json.loads(path.read_text())
        for text in screen["texts"]:
            width, lines = text["frame"]["width"], text.get("lines", 1)
            if lines >= 4 and width < 2 * text.get("size", 0) * screen.get("fontScale", 1):
                problems.append(f"{path.parent.name}/{path.stem}: '{text['text']}' is squeezed into {lines} lines of {width} dp")
    return problems


def loading(root):
    """A page that still loads, by the mark or by the word of the English variant. Only a capture whose answer is held back on purpose may show one, and its name ends in "-loading"."""
    problems = set()
    for path in sorted(pathlib.Path(root).glob("**/captures/*/*.json")):
        name = path.parent.name
        # The gallery of the parts shows every state of a part and asks nobody for an answer.
        if name.endswith("-loading") or name.startswith("blocks-") or MOVING.match(name):
            continue
        for element in json.loads(path.read_text())["elements"]:
            mark, label = element.get("id") or "", element.get("label") or ""
            is_spinner = element.get("role") == "progressIndicator" and not element.get("value")
            if is_spinner or LOADING.search(mark) or path.stem.startswith("english") and label.startswith("Loading"):
                problems.add(f"{name}: shows a page that still loads ({mark or label or "a spinner"}). Wait for the answer, or end its name in -loading if it is held back on purpose")
    return sorted(problems)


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


def check(root, accepted=ACCEPTED, partly=False):
    captures, problems = read_captures(root), squeezed(root) + loading(root)
    files = {path.stem: parsed(path.read_text()) for path in accepted.glob("*.tsv")}
    for name in sorted(files.keys() - captures.keys()) if not partly else ():
        problems.append(f"{name}: accepted, but no longer captured; delete port/accepted/{name}.tsv")
    for name, variants in sorted(captures.items()):
        if name not in files:
            problems.append(f"{name}: nobody has accepted it")
            continue
        for variant in sorted(variants if partly else variants.keys() | files[name].keys()):
            if variant not in files[name]:
                problems.append(f"{name}/{variant}: nobody has accepted it")
                continue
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
    for name, variants in captures.items():
        path = accepted / f"{name}.tsv"
        known = parsed(path.read_text()) if path.is_file() else {}
        path.write_text(written(known | variants))
    return len(captures)


if __name__ == "__main__":
    arguments = [argument for argument in sys.argv[1:] if argument != "--partly"]
    if len(arguments) not in (1, 2) or arguments[0] not in ("check", "accept"):
        sys.exit(__doc__)
    folder = arguments[1] if len(arguments) == 2 else ACCEPTED.parent.parent
    if arguments[0] == "accept":
        print(f"{accept(folder)} captures accepted")
    else:
        found = check(folder, partly="--partly" in sys.argv)
        print("\n".join(found))
        print(f"{len(found)} capture(s) are not as accepted, squeeze a text or still load. Look at the artifact, then: accepted.py accept DIR" if found else "every capture is as accepted")
        sys.exit(bool(found))
