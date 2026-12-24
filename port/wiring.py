#!/usr/bin/env python3
"""Finds what the app could do and nobody asks it to.

    wiring.py    what CI runs: names every callback with a default that no caller ever passes,
                 and every "attach…", "set…Handler" and the like that is never called

A control can be transferred, drawn and tested and still be dead, because the
page above it never says what it should do: the parameter has a default, so
nothing breaks. Only code that ships counts, a test that passes the callback is
no caller. What is meant has a line in port/probes.tsv, kind "unwired".
"""

import collections
import pathlib
import re
import sys

import probes
import source

ROOT = pathlib.Path(__file__).resolve().parent.parent
FUNCTION = re.compile(r"\b(?:fun (?:<[^>]*> )?(?:\w+\.)?|class )(\w+)(?:<[^(]*>)?\s*(?:internal constructor|private constructor)?\(")
# "onRetry: (() -> Unit)? = null", "handshake: suspend () -> Unit = {}", "isChosen: () -> Boolean = { false }". A default that
# does something, such as the clock, is a seam for tests, and what a slot draws (@Composable) is no action.
OPTIONAL = re.compile(r"\b(\w+): (?:\((?:suspend )?\([^()]*\) -> [\w<>?, .]+\)\?|(?:suspend )?\([^()]*\) -> [\w<>?, .]+?) = (?:null|\{\s*(?:[\w, ]+->)?\s*(?:true|false|null)?\s*\})")
HOOK = re.compile(r"\bfun (attach\w+|set\w+(?:Handler|Notifier|Sink|Listener|Observer))\(")


def arguments(text, start):
    """What stands between the brackets that open at `start`, and whether a block follows."""
    depth, at = 0, start
    while at < len(text):
        depth += (text[at] == "(") - (text[at] == ")")
        at += 1
        if not depth:
            break
    return text[start + 1 : at - 1], bool(re.match(r"\s*\{", text[at:]))


def parts(text, types=False):
    """Top level arguments. `types`: the text declares them, so "<" opens a list of types and is no comparison."""
    out, depth, last = [], 0, 0
    for at, char in enumerate(text):
        depth += char in "([{" or types and char == "<"
        depth -= char in ")]}" or types and char == ">" and text[at - 1] != "-"
        if char == "," and depth == 0:
            out.append(text[last:at])
            last = at + 1
    return [part.strip() for part in (*out, text[last:]) if part.strip()]


def unwired(root=ROOT):
    """[(file, function, parameter)] and [(file, hook, "")]"""
    code = {path: "".join('""' if string else piece for string, piece in source.pieces(path.read_text(encoding="utf-8"), kotlin=True))
            for path in sorted(root.glob("**/src/main/kotlin/**/*.kt")) if "testing/src" not in str(path)}
    together = "\n".join(code.values())
    wanted, hooks = collections.OrderedDict(), []
    for path, text in code.items():
        for match in FUNCTION.finditer(text):
            inside, _ = arguments(text, match.end() - 1)
            if "Composable" not in text[max(0, match.start() - 160) : match.start()] and "class " not in match[0]:
                continue
            names = [re.sub(r"^(?:@\w+(?:\([^)]*\))? |private |internal |override |val |var |vararg |crossinline |noinline )+", "", part) for part in parts(inside, types=True)]
            for index, part in enumerate(names):
                if (found := OPTIONAL.match(part)) and "@Composable" not in part:
                    wanted[match[1], found[1]] = (path, index, index == len(names) - 1)
        for match in HOOK.finditer(text):
            if len(re.findall(rf"\b{match[1]}\b", together)) == 1:
                hooks.append((str(path.relative_to(root)), match[1], ""))
    calls = collections.defaultdict(list)
    names = {name for name, _ in wanted}
    for match in re.finditer(r"(?<!fun )(?<!class )\b(\w+)\(", together):
        if match[1] in names:
            inside, block = arguments(together, match.end() - 1)
            calls[match[1]].append((parts(inside), block))
    # "Button(style) { … }" may open without brackets when every argument has a default.
    for match in re.finditer(r"(?<!fun )(?<!class )\b([A-Z]\w+) \{", together):
        if match[1] in names:
            calls[match[1]].append(([], True))
    found = []
    for (name, parameter), (path, index, is_last) in wanted.items():
        passed = any(any(re.match(rf"{parameter} = (?!null$)", argument) for argument in given)
                     or index < len(given) and not re.match(r"\w+ = ", given[index]) or is_last and block
                     for given, block in calls[name])
        if calls[name] and not passed:
            found.append((str(path.relative_to(root)), name, parameter))
    return found + hooks


def main():
    exceptions, used, lines = [row for row in probes.read_exceptions() if row["kind"] == "unwired"], set(), []
    for path, name, parameter in unwired():
        what = f"{name}.{parameter}" if parameter else name
        hits = [n for n, row in enumerate(exceptions) if row["what"] == what]
        used.update(hits)
        if not hits:
            lines.append(f"{path}: {what}: " + ("no caller passes it" if parameter else "nobody calls it"))
    lines += [f"probes.tsv: unwired {row['what']}: no longer needed, take the line out" for n, row in enumerate(exceptions) if n not in used]
    print("\n".join(lines))
    print(f"{len(lines)} problem(s), {len(used)} explained")
    sys.exit(bool(lines))


if __name__ == "__main__":
    main()
