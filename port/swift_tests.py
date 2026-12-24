#!/usr/bin/env python3
"""Which Swift tests belong to the files that are here, and which of them are transferred.

    swift_tests.py --ios <checkout> --write   writes swift-tests.tsv
    swift_tests.py --ios <checkout> --check   fails when the list is not true

A test belongs to the file whose name or type its own name begins with, looked
for in the whole app: one of a file that is not here yet is not listed. The
status is counted, not claimed: "transferred" only when a Kotlin test file has
the same name. Everything else is "open", with the number of its cases.
"""

import argparse
import csv
import pathlib
import re
import sys

PORT = pathlib.Path(__file__).resolve().parent
TYPE = re.compile(r"^\s*(?:public |nonisolated |final |@\w+ )*(?:class|struct|enum|actor|protocol)\s+(\w+)", re.M)
CASE = re.compile(r"@Test\b|\bfunc test\w*\(")
SUFFIX = re.compile(r"(?:Unit|Contract|Regression|Snapshot|Guard)?Tests?$")


def listing(ios, port=PORT):
    rows = csv.DictReader((port / "map.tsv").open(encoding="utf-8"), delimiter="\t")
    done = {row["swift"] for row in rows if row["status"] in ("ported", "adapter")}
    owners = {}
    # The files that are here first: a name that stands in two files belongs to the one that is here.
    sources = {source.relative_to(ios).as_posix(): source for source in sorted((ios / "HealthLog").rglob("*.swift"))}
    for path in sorted(sources, key=lambda path: path not in done):
        for name in [sources[path].stem, *TYPE.findall(sources[path].read_text(encoding="utf-8"))]:
            owners.setdefault(name, path)
    here = {file.stem for file in port.parent.glob("**/src/*est/**/*.kt")}
    lines = ["test\tbelongs to\tcases\tstatus"]
    for test in sorted((ios / "HealthLogTests").rglob("*.swift")):
        name = SUFFIX.sub("", test.stem)
        owner = max((known for known in owners if name.startswith(known)), key=len, default=None)
        cases = len(CASE.findall(test.read_text(encoding="utf-8")))
        if owner and owners[owner] in done and cases:
            status = "transferred" if test.stem in here else "open"
            lines.append(f"{test.relative_to(ios).as_posix()}\t{owners[owner]}\t{cases}\t{status}")
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--check", action="store_true")
    arguments = parser.parse_args()
    text, file = listing(arguments.ios), PORT / "swift-tests.tsv"
    if arguments.write:
        file.write_text(text, encoding="utf-8")
    rows = [line.split("\t") for line in text.splitlines()[1:]]
    done = [row for row in rows if row[3] == "transferred"]
    print(f"{len(done)} of {len(rows)} Swift tests transferred, {sum(int(r[2]) for r in done)} of {sum(int(r[2]) for r in rows)} cases")
    if arguments.check and file.read_text(encoding="utf-8") != text:
        sys.exit("swift-tests.tsv is out of date: run swift_tests.py --write")


if __name__ == "__main__":
    main()
