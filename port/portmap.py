#!/usr/bin/env python3
"""Keeps port/map.tsv: which Swift file became which Kotlin file, and from which release.

A file counts as ported when its Kotlin side has every name it declares and
every fact in it (source.lost_facts): identifiers, texts, paths, curves with
their numbers, feedback, sheets, menus and states, also private ones.

    portmap.py --ios DIR check [--base REF]
                                          what CI runs; names every file that has drifted. With a base, also every
                                          row that was settled there without a change to its Kotlin files
    portmap.py --ios DIR fill             adds rows for new Swift files in scope, fills empty checksums
    portmap.py --ios DIR done SWIFT... [--base REF] [--unchanged REASON]
                                          the Kotlin side now matches the reference. A Swift file that changed needs a
                                          change here too (against origin/main), or the reason why it needs none
    portmap.py --ios DIR ack              same for all changed "dropped" and "deferred" rows without a Kotlin file
    portmap.py --ios DIR stamp FILE...    notes in port/generated.tsv which iOS source a generated file was computed from
    portmap.py --ios DIR behind           takes the lines out of port/behind.tsv whose problem is settled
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
import subprocess
import sys

import behind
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
# "omitted" is not there at all, and the body of the declaration is not looked at. "inlined" is there under another name
# or in another place: only what the line names is excused, every fact of its body still has to be found.
OMITTED = re.compile(r"//\s*omitted:\s*([^:]+):\s*\S")
INLINED = re.compile(r"//\s*inlined:\s*([^:]+):\s*\S")
# A line that means to be one of the two and gives no name or no reason would excuse nothing and tell nobody.
EXCUSE = re.compile(r"//\s*(?:omitted|inlined)\b(?P<rest>.*)")
EMPTY_REASON = re.compile(r"(?i)^(todo|tbd|fixme|later|not yet|not needed|n/?a|none|missing|\W*)\.?$")
# Files the scripts write from running Swift code. Each has a line in generated.tsv.
GENERATED = ["port/vectors/values/*.json", "tools/vectors/values/*.json", "data/src/test/resources/requests/*.json", "data/src/test/resources/overview/*.json", "testing/hermetic/*.json"]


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


def inlined_names(kotlin):
    return {name.strip() for match in INLINED.finditer(kotlin) for name in match[1].split(",")}


def careless_excuses(root):
    """`// omitted` and `// inlined` lines without a name or without a reason that says something."""
    for path in sorted(root.glob("**/src/main/kotlin/**/*.kt")):
        for number, line in enumerate(path.read_text().splitlines(), 1):
            if (match := EXCUSE.search(line)) and '"' not in line[: match.start()]:
                parts = [part.strip() for part in match["rest"].split(":", 2)]
                if len(parts) < 3 or parts[0] or not parts[1] or EMPTY_REASON.match(parts[2]):
                    yield f"{path.relative_to(root)}:{number}: say what is left out and why: '// omitted: name: reason'"


def read_android_only(root, port=PORT):
    """Kotlin files without a Swift file, one glob per line, and what is wrong with the list."""
    path, found, problems = port / "android-only.txt", set(), []
    for line in path.read_text().splitlines() if path.is_file() else ():
        if not line or line[0] == "#":
            continue
        pattern, _, reason = line.partition(": ")
        matches = {str(p.relative_to(root)) for p in root.glob(pattern)}
        found |= matches
        if not matches or not reason:
            problems.append(f"android-only.txt: {pattern} " + ("matches no file" if reason else "has no reason"))
    return found, problems


def unlisted_kotlin(ios, rows, port=PORT):
    """Kotlin files no row names: then a change of their Swift file would go unnoticed."""
    root = port.parent
    listed = {name for row in rows.values() for name in row["kotlin"].split(",") if row["status"] in NEEDS_KOTLIN}
    own, problems = read_android_only(root, port)
    swift = collections.defaultdict(list)
    for path in (ios / "HealthLog").rglob("*.swift"):
        swift[path.stem].append(str(path.relative_to(ios)))
    for path in sorted(root.glob("**/src/main/kotlin/**/*.kt")):
        name = str(path.relative_to(root))
        if name in listed:
            continue
        if path.stem in swift:
            problems.append(f"{name}: no row names it, but {' or '.join(sorted(swift[path.stem]))} carries its name")
        elif name not in own:
            problems.append(f"{name}: no row names it; add it to the row of its Swift file, or to android-only.txt with a reason")
    return problems


def read_generated(port=PORT):
    path = port / "generated.tsv"
    return dict((line.split("\t")[0], line.split("\t")[1:]) for line in path.read_text().splitlines()[1:]) if path.is_file() else {}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()[:16]


def fingerprint(ios):
    """One sign for every Swift file and every text of the app, so values say what they were computed from."""
    total = hashlib.sha256()
    for path in sorted([*(ios / "HealthLog").rglob("*.swift"), *(ios / "HealthLog").rglob("*.xcstrings")]):
        total.update(f"{path.relative_to(ios)} {hashlib.sha256(path.read_bytes()).hexdigest()}\n".encode())
    return total.hexdigest()[:16]


def stamp(ios, names, port=PORT):
    root, lines, version, sources = port.parent, read_generated(port), read_reference(port)["version"], fingerprint(ios)
    for name in names:
        path = pathlib.Path(name).resolve()
        lines[str(path.relative_to(root.resolve()))] = [version, sources, digest(path)]
    body = ["\t".join([name, *cells]) for name, cells in sorted(lines.items()) if (root / name).is_file()]
    (port / "generated.tsv").write_text("\n".join(["file\tios\tsources\tchecksum", *body]) + "\n")


def stale_values(ios, reference, port=PORT):
    """Expected values of another release would stay green after the reference has moved on."""
    root, lines, sources = port.parent, read_generated(port), fingerprint(ios)
    for pattern in GENERATED:
        for path in sorted(root.glob(pattern)):
            name = str(path.relative_to(root))
            version, origin, checksum = lines.get(name, ("an unknown release", "", ""))
            if origin != sources:
                yield f"{name}: computed from the source of iOS {version}, not from the checkout of iOS {reference['version']}; generate it again"
            elif checksum != digest(path):
                yield f"{name}: changed by hand after it was generated"


NO_CHANGE = re.compile(r"iOS \S+ needs no change here: ")


def excuse(version):
    return f"iOS {version} needs no change here: "


def unchanged_since(base, names, root):
    """True when no file of `names` differs from the commit `base`."""
    known = subprocess.run(["git", "-C", str(root), "diff", "--quiet", base, "--", *names]).returncode == 0
    fresh = subprocess.run(["git", "-C", str(root), "ls-files", "--others", "--exclude-standard", "--", *names], capture_output=True, text=True).stdout
    return known and not fresh.strip()


def settled_without_work(base, port=PORT):
    """Rows with a new checksum since `base` whose Kotlin files are the old ones."""
    root = port.parent
    text = subprocess.run(["git", "-C", str(root), "show", f"{base}:{(port / 'map.tsv').relative_to(root)}"], check=True, capture_output=True, text=True).stdout
    before = {cells[0]: cells for cells in (line.split("\t") for line in text.splitlines()[1:])}
    for path, row in read_rows(port).items():
        _, checksum, *_, note = before.get(path, [path, row["checksum"], ""])
        # A reason counts when it is new. It may be of a release in between, when a branch follows two at once.
        excused = len(NO_CHANGE.findall(row["note"])) > len(NO_CHANGE.findall(note))
        if row["status"] in NEEDS_KOTLIN and checksum != row["checksum"] and not excused and unchanged_since(base, row["kotlin"].split(","), root):
            yield f"{path}: settled for iOS {row['ios']}, but its Kotlin files did not change; transfer the change or run done --unchanged REASON"


def read_texts(ios):
    path = ios / "HealthLog/Resources/Localizable.xcstrings"
    return source.catalogue(json.loads(path.read_text())["strings"]) if path.is_file() else {}


def missing_names(swift, kotlin):
    """Names the Swift file declares that appear nowhere in its Kotlin files."""
    omitted = omitted_names(kotlin) | inlined_names(kotlin)
    code = source.strip(kotlin, kotlin=True)

    def found(name):
        first = f"[{name[0].lower()}{name[0].upper()}]"
        return re.search(rf"(?:\b|Local){first}{re.escape(name[1:])}\b", code)

    return [name for name in source.declared_names(swift) if name not in omitted and not found(name)]


def check(ios, port=PORT, base=None):
    """Returns the list of problems, empty when the map is right."""
    root, reference, rows, problems, untouched = port.parent, read_reference(port), read_rows(port), [], []
    scope, _, unclear = read_scope(ios, port)
    problems += unclear + unlisted_kotlin(ios, rows, port) + list(stale_values(ios, reference, port)) + list(careless_excuses(root))
    problems += settled_without_work(base, port) if base else []
    texts, views = read_texts(ios), source.view_names(path.read_text() for path in (ios / "HealthLog").rglob("*.swift"))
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
        kotlin = [root / name for name in row["kotlin"].split(",") if name]
        written = [name for name in row["kotlin"].split(",") if name and (root / name).is_file()]
        if row["status"] not in NEEDS_KOTLIN | {"open"} and written:
            report(f"{row['status']}, but {', '.join(written)} exists; it is ported or adapter")
        if not (ios / path).is_file():
            report(f"no longer part of iOS {reference['version']}")
            continue
        swift = (ios / path).read_text()
        if row["checksum"] != source.checksum(swift):
            report(f"changed since iOS {row['ios']}, reference is iOS {reference['version']} ({row['status']})")
            continue
        if row["ios"] != reference["version"]:
            untouched.append(path)
        if row["status"] not in NEEDS_KOTLIN:
            continue
        absent = [str(k.relative_to(root)) for k in kotlin if not k.is_file()]
        if absent or not kotlin:
            report(f"{row['status']}, but the Kotlin file is missing: {', '.join(absent) or 'none named'}")
        elif row["status"] == "ported":
            code = "\n".join(k.read_text() for k in kotlin)
            facts = source.lost_facts(swift, code, texts, string_name, omitted_names(code), views)
            names = missing_names(swift, code) + [fact for fact in facts if fact not in inlined_names(code)]
            if names:
                report(f"ported without {', '.join(names)}; transfer them, write '// omitted: name: reason', or '// inlined: name: where' for a name whose body is here")
    # One line, so the files that did change are not buried under it.
    if untouched:
        problems.append(f"{len(untouched)} row(s) did not change and still name an older iOS; run ack")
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


def settle(ios, paths, port=PORT, status=None, base=None, unchanged=None):
    reference, rows = read_reference(port), read_rows(port)
    for path in paths:
        if path not in rows:
            sys.exit(f"{path}: no row in map.tsv")
        checksum = source.checksum((ios / path).read_text())
        if base and rows[path]["checksum"] not in ("", checksum) and unchanged_since(base, rows[path]["kotlin"].split(","), port.parent):
            if not unchanged:
                sys.exit(f"{path} changed, its Kotlin files did not. Transfer the change, or say why there is none: done --unchanged REASON")
            rows[path]["note"] = "; ".join(filter(None, [rows[path]["note"], excuse(reference["version"]) + unchanged]))
        rows[path]["checksum"] = checksum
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
        and (row["status"] in ("dropped", "deferred") and not any((port.parent / name).is_file() for name in row["kotlin"].split(",") if name)
             or row["checksum"] == source.checksum((ios / path).read_text()))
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
    parser.add_argument("command", choices=["check", "fill", "done", "ack", "stamp", "behind", "list", "string-name"])
    parser.add_argument("names", nargs="*")
    parser.add_argument("--status")
    parser.add_argument("--package")
    parser.add_argument("--base")
    parser.add_argument("--unchanged")
    options = parser.parse_args()
    if options.command == "string-name":
        print("\n".join(f"{string_name(key)}\t{key}" for key in options.names))
        return
    if not options.ios or not (options.ios / "HealthLog").is_dir():
        sys.exit("--ios must point at a checkout of the iOS source")
    if options.command == "fill":
        fill(options.ios)
    elif options.command == "done":
        settle(options.ios, options.names, status="ported", base=options.base or "origin/main", unchanged=options.unchanged)
    elif options.command == "ack":
        acknowledge(options.ios)
    elif options.command == "stamp":
        stamp(options.ios, options.names)
    elif options.command == "behind":
        behind.write(check(options.ios), options.ios, read_rows(), fingerprint(options.ios))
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
        problems, listed = behind.judge(check(options.ios, base=options.base), options.ios, read_rows(), fingerprint(options.ios), base=options.base)
        totals = collections.Counter(row["status"] for row in read_rows().values())
        print("\n".join(problems))
        rows, later = read_rows(), read_scope(options.ios)[1]
        print(f"{len(problems)} problem(s). " + ", ".join(f"{totals[s]} {s}" for s in STATUSES) + f", {sum(path not in rows for path in later)} in later packages")
        if listed:
            print(f"{listed} known difference(s) in {behind.NAME}: listed, not solved.")
        sys.exit(bool(problems))


if __name__ == "__main__":
    main()
