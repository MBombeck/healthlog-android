"""The known differences to the iOS source in port/behind.tsv: listed one by one, not solved.

A line names one file, one problem of portmap.py, and what both sides were
when it was written down; for values computed from Swift the one side is all of
the source. It covers that and nothing else, so a listed file that somebody
touches has to be settled. The list only gets shorter.
"""

import hashlib
import pathlib
import subprocess

PORT = pathlib.Path(__file__).resolve().parent
NAME = "behind.tsv"
COLUMNS = ["file", "ios", "android", "problem"]


def digest(paths):
    """Of the files as they are; "-" when there is none."""
    there = [path for path in paths if path.is_file()]
    return hashlib.sha256(b"\0".join(path.read_bytes() for path in there)).hexdigest()[:16] if there else "-"


def parse(text):
    lines = [line.split("\t") for line in text.splitlines()]
    if not lines or lines[0] != COLUMNS or any(len(cells) != len(COLUMNS) for cells in lines):
        raise SystemExit(f"{NAME}: the columns are {', '.join(COLUMNS)}")
    return [tuple(cells) for cells in lines[1:]]


def read(port=PORT):
    path = port / NAME
    return parse(path.read_text()) if path.is_file() else []


def before(base, port=PORT):
    """The list at the commit `base`, None when there was none yet."""
    root = port.parent
    shown = subprocess.run(["git", "-C", str(root), "show", f"{base}:{port.name}/{NAME}"], capture_output=True, text=True)
    return parse(shown.stdout) if shown.returncode == 0 else None


def entry(problem, ios, rows, sources, port=PORT):
    """What a line for this problem has to say. None for one that is neither about a Swift file nor about old values from Swift."""
    name, _, text = problem.partition(": ")
    if text.startswith("computed from the source of iOS"):
        return name, sources, digest([port.parent / name]), text
    if not name.startswith("HealthLog/") or not name.endswith(".swift"):
        return None
    kotlin = rows.get(name, {}).get("kotlin", "")
    return name, digest([ios / name]), digest([port.parent / part for part in kotlin.split(",") if part]), text


def judge(problems, ios, rows, sources, port=PORT, base=None):
    """Splits what portmap.py found: the problems that count, and how many are listed."""
    listed, found = read(port), {problem: entry(problem, ios, rows, sources, port) for problem in problems}
    known = {(line[0], line[3]) for line in listed}
    counts = [f"{problem} (listed in {NAME}, but one side has changed since: settle it)" if line and (line[0], line[3]) in known else problem
              for problem, line in found.items() if line is None or line not in listed]
    open_now = {(line[0], line[3]) for line in found.values() if line}
    counts += [f"{line[0]}: listed in {NAME}, but not a problem any more ({line[3]}); take the line out" for line in listed if (line[0], line[3]) not in open_now]
    counts += [f"{name}: twice in {NAME}" for name in sorted({line[0] for line in listed if listed.count(line) > 1})]
    if base and (old := before(base, port)) is not None:
        counts += [f"{line[0]}: new or altered in {NAME}, which only gets shorter; settle it instead" for line in listed if line not in old]
    return counts, len(problems) - sum(line is None or line not in listed for line in found.values())


def write(problems, ios, rows, sources, port=PORT):
    """The first list. After that only lines that are settled go."""
    current = {line for problem in problems if (line := entry(problem, ios, rows, sources, port))}
    if (port / NAME).is_file():
        current &= set(read(port))
    (port / NAME).write_text("\n".join("\t".join(line) for line in [COLUMNS, *sorted(current)]) + "\n")
