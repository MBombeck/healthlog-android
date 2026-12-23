#!/usr/bin/env python3
"""Keeps port/map.tsv: which Swift file became which Kotlin file, and from which release.

A file counts as ported when its Kotlin side has every name it declares and
every fact in it (source.lost_facts): identifiers, texts, paths, curves with
their numbers, feedback, sheets, menus and states, also private ones.

    portmap.py --ios DIR check            what CI runs; names every file that has drifted
    portmap.py --ios DIR fill             adds rows for new Swift files in scope, fills empty checksums
    portmap.py --ios DIR done SWIFT...    the Kotlin side now matches the reference
    portmap.py --ios DIR ack              same for all changed "dropped" and "deferred" rows
    portmap.py --ios DIR list [--status S] [--package P]
    portmap.py string-name KEY...         Android resource name for a key of the string catalogue

DIR is a checkout of the iOS source at the commit named in port/ios-ref.
"""

import argparse
import collections
import fnmatch
import hashlib
import json
import pathlib
import re
import sys

import source

PORT = pathlib.Path(__file__).resolve().parent
COLUMNS = ["swift", "checksum", "ios", "kotlin", "status", "package", "captures", "note"]
STATUSES = {
    "open": "still to be transferred",
    "ported": "transferred file by file",
    "adapter": "same interface, written for Android",
    "deferred": "comes in a later package",
    "dropped": "no counterpart on Android",
}
NEEDS_KOTLIN = {"ported", "adapter"}
NEEDS_NOTE = {"adapter", "deferred", "dropped"}
# "later S6 100: HealthLog/Screens/Insights/*.swift", see port/scope.txt.
LATER = re.compile(r"later (\S+) (\d+): (\S+)")
OMITTED = re.compile(r"//\s*omitted:\s*([^:]+):\s*\S")


def read_reference(port=PORT):
    lines = (line.split("=", 1) for line in (port / "ios-ref").read_text().splitlines() if "=" in line and line[0] != "#")
    return {key.strip(): value.strip() for key, value in lines}


def read_rows(port=PORT):
    lines = (port / "map.tsv").read_text().splitlines()
    if lines[0].split("\t") != COLUMNS:
        sys.exit("map.tsv: the header does not match " + ", ".join(COLUMNS))
    rows = collections.OrderedDict()
    for number, line in enumerate(lines[1:], 2):
        cells = line.split("\t")
        if len(cells) != len(COLUMNS):
            sys.exit(f"map.tsv:{number}: {len(cells)} columns instead of {len(COLUMNS)}")
        row = dict(zip(COLUMNS, cells))
        if row["swift"] in rows:
            sys.exit(f"map.tsv:{number}: {row['swift']} is listed twice")
        rows[row["swift"]] = row
    return rows


def write_rows(rows, port=PORT):
    body = ["\t".join(row[c] for c in COLUMNS) for _, row in sorted(rows.items())]
    (port / "map.tsv").write_text("\n".join(["\t".join(COLUMNS), *body]) + "\n")


def read_scope(ios, port=PORT):
    """The Swift files that must have a row, the ones a later package takes with its name, and what is wrong with port/scope.txt."""
    files = sorted(str(p.relative_to(ios)) for p in (ios / "HealthLog").rglob("*.swift"))
    scope, later, problems = set(), {}, []
    for line in (port / "scope.txt").read_text().splitlines():
        if not line or line[0] == "#":
            continue
        postponed = LATER.fullmatch(line)
        pattern = postponed[3] if postponed else line
        matches = [f for f in files if fnmatch.fnmatchcase(f, pattern)]
        if not postponed:
            scope.update(matches)
            if not matches:
                problems.append(f"scope.txt: {pattern} matches no Swift file")
            continue
        for path in matches:
            later.setdefault(path, postponed[1])
        if len(matches) != int(postponed[2]):
            problems.append(f"scope.txt: {pattern} matches {len(matches)} Swift files, not {postponed[2]}; look at what came or went, then correct the number")
    problems += [f"{path}: scope.txt does not say what happens to it" for path in files if path not in scope and path not in later]
    return sorted(scope), {path: package for path, package in later.items() if path not in scope}, problems


def omitted_names(kotlin):
    return {name.strip() for match in OMITTED.finditer(kotlin) for name in match[1].split(",")}


def read_texts(ios):
    path = ios / "HealthLog/Resources/Localizable.xcstrings"
    return source.catalogue(json.loads(path.read_text())["strings"]) if path.is_file() else {}


def missing_names(swift, kotlin):
    """Names the Swift file declares that appear nowhere in its Kotlin files."""
    omitted = omitted_names(kotlin)
    code = source.strip(kotlin, kotlin=True)

    def found(name):
        first = f"[{name[0].lower()}{name[0].upper()}]"
        return re.search(rf"(?:\b|Local){first}{re.escape(name[1:])}\b", code)

    return [name for name in source.declared_names(swift) if name not in omitted and not found(name)]


def check(ios, port=PORT):
    """Returns the list of problems, empty when the map is right."""
    root, reference, rows, problems = port.parent, read_reference(port), read_rows(port), []
    scope, _, unclear = read_scope(ios, port)
    problems += unclear
    texts = read_texts(ios)
    problems += [f"{path}: no row in map.tsv" for path in scope if path not in rows]
    for path, row in rows.items():
        def report(text, path=path):
            problems.append(f"{path}: {text}")

        if row["status"] not in STATUSES:
            report(f"unknown status {row['status']!r}")
            continue
        if row["status"] == "open" and reference["first_pass_complete"] == "true":
            report("still open, but the first pass is marked complete")
        if row["status"] in NEEDS_NOTE and not row["note"]:
            report(f"{row['status']} without a reason in the note column")
        if not (ios / path).is_file():
            report(f"no longer part of iOS {reference['version']}")
            continue
        swift = (ios / path).read_text()
        if row["checksum"] != source.checksum(swift):
            report(f"changed since iOS {row['ios']}, reference is iOS {reference['version']} ({row['status']})")
            continue
        if row["ios"] != reference["version"]:
            report(f"unchanged, but the row names iOS {row['ios']}; run ack or done")
        kotlin = [root / name for name in row["kotlin"].split(",") if name]
        if row["status"] not in NEEDS_KOTLIN:
            continue
        absent = [str(k.relative_to(root)) for k in kotlin if not k.is_file()]
        if absent or not kotlin:
            report(f"{row['status']}, but the Kotlin file is missing: {', '.join(absent) or 'none named'}")
        elif row["status"] == "ported":
            code = "\n".join(k.read_text() for k in kotlin)
            names = missing_names(swift, code) + source.lost_facts(swift, code, texts, string_name, omitted_names(code))
            if names:
                report(f"ported without {', '.join(names)}; transfer them or write '// omitted: name: reason'")
    return problems


def fill(ios, port=PORT):
    reference, rows = read_reference(port), read_rows(port)
    for path in read_scope(ios, port)[0]:
        rows.setdefault(path, dict.fromkeys(COLUMNS, "") | {"swift": path, "status": "open"})
    for path, row in rows.items():
        if not row["checksum"]:
            row["checksum"] = source.checksum((ios / path).read_text())
            row["ios"] = reference["version"]
    write_rows(rows, port)


def settle(ios, paths, port=PORT, status=None):
    reference, rows = read_reference(port), read_rows(port)
    for path in paths:
        if path not in rows:
            sys.exit(f"{path}: no row in map.tsv")
        rows[path]["checksum"] = source.checksum((ios / path).read_text())
        rows[path]["ios"] = reference["version"]
        if status and rows[path]["status"] != "adapter":
            rows[path]["status"] = status
    write_rows(rows, port)


def acknowledge(ios, port=PORT):
    """Settles rows without Kotlin, and rows whose Swift file did not change."""
    rows = read_rows(port)
    settle(ios, [
        path for path, row in rows.items()
        if (ios / path).is_file()
        and (row["status"] in ("dropped", "deferred") or row["checksum"] == source.checksum((ios / path).read_text()))
    ], port)


def string_name(key):
    """Dotted keys keep their words. Any other key gets a hash, so two texts never share a name."""
    if re.fullmatch(r"[a-z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+", key):
        return key.replace(".", "_").lower()
    words = re.sub(r"%(\d+\$)?[a-zA-Z@]+", " ", key)
    slug = re.sub(r"[^a-z0-9]+", "_", words.lower()).strip("_")[:40].strip("_")
    return f"t_{slug}_{hashlib.sha256(key.encode()).hexdigest()[:4]}".replace("__", "_")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path)
    parser.add_argument("command", choices=["check", "fill", "done", "ack", "list", "string-name"])
    parser.add_argument("names", nargs="*")
    parser.add_argument("--status")
    parser.add_argument("--package")
    options = parser.parse_args()
    if options.command == "string-name":
        print("\n".join(f"{string_name(key)}\t{key}" for key in options.names))
        return
    if not options.ios or not (options.ios / "HealthLog").is_dir():
        sys.exit("--ios must point at a checkout of the iOS source")
    if options.command == "fill":
        fill(options.ios)
    elif options.command == "done":
        settle(options.ios, options.names, status="ported")
    elif options.command == "ack":
        acknowledge(options.ios)
    elif options.command == "list":
        lines = collections.Counter()
        for path, row in read_rows().items():
            if options.status in (None, row["status"]) and options.package in (None, row["package"]):
                count = source.code_lines((options.ios / path).read_text())
                lines["files"] += 1
                lines["code lines"] += count
                print(f"{row['status']:9}{row['package']:13}{count:5}  {path}  {row['note']}")
        print(dict(lines))
    else:
        problems = check(options.ios)
        totals = collections.Counter(row["status"] for row in read_rows().values())
        print("\n".join(problems))
        rows, later = read_rows(), read_scope(options.ios)[1]
        print(f"{len(problems)} problem(s). " + ", ".join(f"{totals[s]} {s}" for s in STATUSES) + f", {sum(path not in rows for path in later)} in later packages")
        sys.exit(bool(problems))


if __name__ == "__main__":
    main()
