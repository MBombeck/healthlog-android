#!/usr/bin/env python3
"""Judges what the captures found out about themselves.

    probes.py check [DIR]    what CI runs after the tests, on the captures below DIR
                             --partly: the captures of some modules, which cannot say that a line of probes.tsv is not needed
    probes.py list [DIR]     every control that was touched, with what it did

Four questions, all about our own screens, none needs the iPhone:

- silent    a button, switch or row that was touched and nothing happened: no page, no sheet, no address,
            no change, nothing composed. A dead control is a mistake, never a step on the way.
- nameless  a control TalkBack can only call "button", because its words stand in an element of their own.
- restless  a composable that runs again in every other frame while the page scrolls or a sheet moves.
            Read the value in the layout or in the drawing instead.
- unseen    a screen that stopped answering before every control was tried, or that could not be shown twice.

The first, third and fourth come from `probe/touch.json`, which a capture writes when the tests run with
-Phealthlog.probes=true, the second from every tree. What is meant stands in port/probes.tsv with a reason.
"""

import collections
import fnmatch
import json
import pathlib
import re
import sys

PORT = pathlib.Path(__file__).resolve().parent
COLUMNS = ["kind", "capture", "what", "reason"]
# The other kinds in the list belong to wiring.py, shown.py and flows.py.
KINDS = ("silent", "nameless", "restless", "unseen")
# These only ask what holds where they are called: the caller runs again, and it is named beside them.
ASKING = re.compile(r"designsystem\.(hlAnimation|localizedString|textStyle|<get-)")
# These hold one moment of a movement, or test the capture itself.
OF_THE_TESTS = re.compile(r"(motion|reduced|keyboard|example|harness|sheet-test|add-medication-test)")


def read_exceptions(path=PORT / "probes.tsv"):
    lines = path.read_text(encoding="utf-8").splitlines() if path.is_file() else ["\t".join(COLUMNS)]
    if lines[0].split("\t") != COLUMNS:
        sys.exit(f"{path.name}: the columns are {', '.join(COLUMNS)}")
    rows = [dict(zip(COLUMNS, line.split("\t"))) for line in lines[1:] if line]
    for row in rows:
        if len(row.get("reason", "").split()) < 3:
            sys.exit(f"{path.name}: {row['kind']} {row['capture']} {row['what']}: the reason is missing or says nothing")
    return rows


def name_of(element):
    return element.get("id") or element.get("label") or element["role"]


def nameless(screen):
    """Controls without a word of their own."""
    for element in screen["elements"]:
        # A wheel says its value, as on iOS.
        said = element.get("label") or element["role"] == "slider" and element.get("value")
        if element.get("actionable") and not said and element["role"] in ("button", "switch", "checkbox", "slider", "popUpButton"):
            frame = element["frame"]
            yield element.get("id") or f"{element['role']} at {frame['x']:g} {frame['y']:g}, {frame['width']:g} x {frame['height']:g}"


def callers(runs):
    return {what: count for what, count in runs.items() if not ASKING.match(what)} or runs


def findings(folder):
    """[(kind, capture, what, detail)]"""
    for path in sorted(pathlib.Path(folder).glob("**/captures/*/englishDark.json")):
        if not OF_THE_TESTS.match(path.parent.name):
            for what in dict.fromkeys(nameless(json.loads(path.read_text(encoding="utf-8")))):
                yield "nameless", path.parent.name, what, "TalkBack has nothing to say but its role"
    for path in sorted(pathlib.Path(folder).glob("**/captures/*/probe/touch.json")):
        name = path.parent.parent.name
        if OF_THE_TESTS.match(name) and not name.startswith("motion-quiet"):
            continue
        probe = json.loads(path.read_text(encoding="utf-8"))
        for what, runs in callers(probe.get("scroll") or {}).items():
            yield "restless", name, what, f"ran in {runs} of {probe['frames']} frames of one motion"
        for touch in probe["touches"]:
            what = f"{touch['role']} {touch['what']}"
            if touch["effect"] == "none":
                yield "silent", name, what, "nothing happened"
            elif touch["effect"].startswith("failed"):
                yield "silent", name, what, touch["effect"]
            for where, runs in callers(touch.get("restless", {})).items():
                yield "restless", name, where, f"ran in {runs} frames after a touch on {what}"
        if probe.get("stopped"):
            yield "unseen", name, "the rest of the screen", probe["stopped"]


def check(folder, exceptions, partly=False):
    exceptions = [row for row in exceptions if row["kind"] in KINDS]
    found, used, wrong = list(findings(folder)), set(), collections.OrderedDict()
    for kind, capture, what, detail in found:
        hits = [n for n, row in enumerate(exceptions) if row["kind"] == kind and fnmatch.fnmatchcase(capture, row["capture"])
                and (what == row["what"] or fnmatch.fnmatchcase(what, row["what"]))]
        used.update(hits)
        if not hits:
            wrong.setdefault((kind, what, detail if kind != "restless" else ""), []).append(capture)
    lines = [f"{kind}: {what}: {detail or 'runs again in every other frame while something moves'} ({places[0]}{f' and {len(places) - 1} more' if len(places) > 1 else ''})"
             for (kind, what, detail), places in wrong.items()]
    # A name is the same in every run. What a touch does is not: a control is tried once, on the first capture that shows
    # it, and which that is depends on the order and the speed of the tests. So such a line goes when its captures are gone,
    # which only a run with every module and every probe can say. With some of the modules nothing is said about any line.
    touches = list(pathlib.Path(folder).glob("**/captures/*/probe/touch.json"))
    touched, names = len(touches), {path.parent.parent.name for path in touches}
    stale = [f"probes.tsv: {row['kind']} {row['capture']} {row['what']}: no longer needed, take the line out"
             for n, row in enumerate(exceptions) if n not in used and not partly
             and (row["kind"] == "nameless" or touched > 100 and not fnmatch.filter(names, row["capture"]))]
    counts = collections.Counter(kind for kind, *_ in found)
    return lines + stale, f"{touched} screens touched, " + ", ".join(f"{counts[kind]} {kind}" for kind in KINDS)


def main():
    arguments = [argument for argument in sys.argv[1:] if argument != "--partly"]
    if len(arguments) not in (1, 2) or arguments[0] not in ("check", "list"):
        sys.exit(__doc__)
    folder = pathlib.Path(arguments[1]) if len(arguments) == 2 else PORT.parent
    if arguments[0] == "list":
        for path in sorted(folder.glob("**/captures/*/probe/touch.json")):
            for touch in json.loads(path.read_text(encoding="utf-8"))["touches"]:
                print(f"{path.parent.parent.name}\t{touch['role']}\t{touch['what']}\t{touch['effect']}")
        return
    lines, figures = check(folder, read_exceptions(), partly="--partly" in sys.argv)
    print("\n".join([*lines, figures]))
    sys.exit(bool(lines))


if __name__ == "__main__":
    main()
