#!/usr/bin/env python3
"""Finds the states of a transferred screen that no capture has ever shown.

    shown.py --ios DIR check    what CI runs: every accessibilityIdentifier of a ported view stands in a capture
    shown.py --ios DIR list     each ported view with the captures its identifiers were seen in

A screen can be there and its error, its empty state or its locked state never
have been looked at. Each of them has an identifier in Swift, so an identifier
that is in no tree of port/accepted is a state nobody has seen. Take a capture
of it, or write a line into port/probes.tsv, kind "unshown", with the reason.
"""

import argparse
import collections
import pathlib
import re
import sys

import portmap
import probes
import source

INTERPOLATION = re.compile(r"\\\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)")
IDENTIFIER = re.compile(r'accessibilityIdentifier\(\s*"((?:[^"\\]|\\\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\))*)"')


def pattern(identifier):
    """"med.take.\\(id)" fits every identifier that begins like it."""
    return re.compile(".+".join(map(re.escape, INTERPOLATION.split(identifier))))


def seen(accepted=portmap.PORT / "accepted"):
    """{identifier: {captures}} of everything somebody has looked at."""
    found = collections.defaultdict(set)
    for path in accepted.glob("*.tsv"):
        for identifier in re.findall(r"(?:\t| )id=(\S+)", path.read_text(encoding="utf-8")):
            found[identifier].add(path.stem)
    return found


def shown(ios, port=portmap.PORT):
    """{Swift file: {identifier: {captures}}} of every ported view."""
    trees, found = seen(port / "accepted"), {}
    for path, row in portmap.read_rows(port).items():
        if row["status"] != "ported" or not (ios / path).is_file():
            continue
        code = "\n".join((port.parent / name).read_text(encoding="utf-8") for name in row["kotlin"].split(","))
        omitted = portmap.omitted_names(code)
        names = [name for name in IDENTIFIER.findall(source.shipped((ios / path).read_text(encoding="utf-8"), omitted)) if name not in omitted]
        if names:
            found[path] = {name: set().union(*(captures for one, captures in trees.items() if pattern(name).fullmatch(one)), set()) for name in names}
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    parser.add_argument("command", choices=["check", "list"])
    options = parser.parse_args()
    found = shown(options.ios)
    if options.command == "list":
        for path, names in found.items():
            print(f"{path}\t{', '.join(sorted(set().union(*names.values()))) or '-'}")
        return
    exceptions, used, lines = [row for row in probes.read_exceptions() if row["kind"] == "unshown"], set(), []
    for path, names in found.items():
        for name, captures in names.items():
            if captures:
                continue
            hits = [n for n, row in enumerate(exceptions) if row["what"] == name]
            used.update(hits)
            if not hits:
                lines.append(f"{path}: {name}: no capture shows it; take one of this state, or say in probes.tsv why there is none")
    lines += [f"probes.tsv: unshown {row['what']}: a capture shows it now, take the line out" for n, row in enumerate(exceptions) if n not in used]
    print("\n".join(lines))
    print(f"{sum(map(len, found.values()))} identifiers of {len(found)} views, {len(used)} in no capture yet, {len(lines)} problem(s)")
    sys.exit(bool(lines))


if __name__ == "__main__":
    main()
