#!/usr/bin/env python3
"""Finds requests of transferred repositories that no recorded flow ever sends.

    flows.py --ios DIR    what CI runs: every path a ported repository or sign-in service names is asked in a flow

RequestReplayTest proves that a flow asks the server for the same things as on
the iPhone. It says nothing about a request that is in no flow: nobody has
compared its method, its query and its body. Add the flow in tools/requests, or
write a line into port/probes.tsv, kind "unasked", with the reason.
"""

import argparse
import json
import pathlib
import re
import sys

import portmap
import probes
import shown
import source

PATH = re.compile(r'"(/api/(?:[^"\\]|\\\((?:[^()]|\([^()]*\))*\))+)"')
# Lists of paths that carry a rule, and send nothing.
SENDS = re.compile(r"HealthLog/(Repositories/|Services/AuthService)")


def asked(root):
    return {exchange["path"] for path in (root / "data/src/test/resources").glob("*/*.json") for exchange in json.loads(path.read_text(encoding="utf-8")).get("exchanges", ())}


def unasked(ios, port=portmap.PORT):
    """[(Swift file, path)]"""
    known, found = asked(port.parent), []
    for path, row in portmap.read_rows(port).items():
        if row["status"] not in portmap.NEEDS_KOTLIN or not SENDS.match(path) or not (ios / path).is_file():
            continue
        code = "\n".join((port.parent / name).read_text(encoding="utf-8") for name in row["kotlin"].split(","))
        omitted = portmap.omitted_names(code)
        for literal in dict.fromkeys(PATH.findall(source.shipped((ios / path).read_text(encoding="utf-8"), omitted))):
            fits = shown.pattern(literal.split("?")[0])
            if literal.split("\\(")[0] not in omitted and not any(fits.fullmatch(one) for one in known):
                found.append((path, shown.INTERPOLATION.sub("{id}", literal)))
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    exceptions, used, lines = [row for row in probes.read_exceptions() if row["kind"] == "unasked"], set(), []
    for path, literal in unasked(parser.parse_args().ios):
        hits = [n for n, row in enumerate(exceptions) if row["what"] == literal]
        used.update(hits)
        if not hits:
            lines.append(f"{path}: {literal}: in no recorded flow; add one in tools/requests, or say in probes.tsv why there is none")
    lines += [f"probes.tsv: unasked {row['what']}: a flow asks it now, take the line out" for n, row in enumerate(exceptions) if n not in used]
    print("\n".join(lines))
    print(f"{len(lines)} problem(s), {len(used)} explained")
    sys.exit(bool(lines))


if __name__ == "__main__":
    main()
