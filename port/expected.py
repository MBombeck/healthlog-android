#!/usr/bin/env python3
"""Holds our captures against what the Swift source says outright about its own layout.

    expected.py --ios DIR check [CAPTURES]    what CI runs after the tests: names every text in the wrong style or
                                              colour, every block of the wrong height and every wrong gap
        --partly                              the captures of some modules: a word whose own page belongs to another
                                              module is left to the run that has them all
    expected.py --ios DIR list                what the source says, one line each

No picture of the iPhone is needed for this. A `Text("key")` with a role or a
font names its size, weight and colour; `.frame(minHeight: 44)` in front of an
identifier names a height; `VStack(spacing: 12)` around two things that can be
found again names a gap. A word that also stands elsewhere is only wrong when no
capture shows it as its source says. What is computed on the iPhone (a style that comes from
outside, a text with a condition) says nothing here and is left to treediff.py.
Only files that are ported count. A difference that is meant has a line in
port/reference/accepted.tsv, with the kind "font", "color", "height" or "gap"
and the name of this list as `what`.
"""

import argparse
import collections
import dataclasses
import json
import pathlib
import re
import sys

import portmap
import source
import tokens
import tree
import treediff

SIZES = {"largeTitle": 34, "title": 28, "title2": 22, "title3": 20, "headline": 17, "body": 17, "callout": 16, "subheadline": 15, "footnote": 13, "caption": 12, "caption2": 11}
WEIGHTS = {"ultraLight": 100, "thin": 200, "light": 300, "regular": 400, "medium": 500, "semibold": 600, "bold": 700, "heavy": 800, "black": 900}
# Only these two show the sizes as they are written: the others are scaled or in a script with widths of its own.
PLAIN = {"germanLight": "de", "englishDark": "en"}
SLACK = 0.6
# The gallery of the blocks and the tests of the captures show words that belong to no screen.
OF_NO_SCREEN = re.compile(r"(blocks|sheet|harness|example|motion|reduced|keyboard|refresh|date-picker|add-medication-test)")
# What a building block sets its words in: (label of the argument, the modifiers its Swift file puts on the text).
ROW_TITLE = [("font", ".hlSubhead.weight(.medium)"), ("foregroundStyle", "HLText.primary")]
BLOCKS = {
    "HLCard": ("", [("hlText", ".cardTitle")]),
    "HLSectionHeader": ("", [("hlText", ".groupHeader")]),
    "HLEmptyNote": ("", [("font", ".hlSubhead"), ("foregroundStyle", "HLText.secondary")]),
    "HLRowTitle": ("", ROW_TITLE), "HLFormPicker": ("", ROW_TITLE), "HLDrillRow": ("", ROW_TITLE), "HLSettingsActionRow": ("title", ROW_TITLE),
    "HLSettingsRow": ("title", ROW_TITLE), "HLSettingsToggleRow": ("title", ROW_TITLE), "HLIntStepperRow": ("titleKey", ROW_TITLE), "HLRowLayout": ("title", ROW_TITLE),
}
BUTTONS = {"compact": "HLHitTarget.minimum", "regular": "HLLayout.buttonHeight", "large": "HLLayout.onboardingButtonHeight"}
CLOSING = {"(": ")", "{": "}", "[": "]"}


@dataclasses.dataclass
class Call:
    """`Name(arguments) { content }.modifier(…)`"""
    name: str
    arguments: str
    content: list
    modifiers: list
    line: int


def balanced(text, start):
    """The text inside the bracket that opens at `start`, and the index behind it. Strings are skipped."""
    closing, depth, at = CLOSING[text[start]], 0, start
    while at < len(text):
        if text[at] == '"':
            at = source._string_end(text, at, 0, "\\(")
            continue
        depth += (text[at] == text[start]) - (text[at] == closing)
        at += 1
        if not depth:
            return text[start + 1 : at - 1], at
    return text[start + 1 :], at


def tail(text, at):
    """Arguments and closures that follow at `at`: ("(…)", [closures], index behind)."""
    arguments, closures = "", []
    if text[at : at + 1] == "(":
        arguments, at = balanced(text, at)
    while match := re.compile(r"[ \t]*(?:\w+: ?)?(?=\{)" if closures else r"[ \t]*(?=\{)").match(text, at):
        inside, at = balanced(text, match.end())
        closures.append(inside)
    return arguments, closures, at


CALL = re.compile(r"(?<![\w.])([A-Z]\w*)(?:<[\w, .]+>)?(?=\(| \{)")
MODIFIER = re.compile(r"\s*\.(\w+)")


def calls(text, line=1):
    """The views a block builds, in order, each with its chain. Conditions and loops stay visible as calls named "if"."""
    found, at = [], 0
    pattern = re.compile(CALL.pattern + r"|\b(if|else|switch|for|ForEach|Group)\b")
    while match := pattern.search(text, at):
        begin = line + text.count("\n", 0, match.start())
        if text.count('"', text.rfind("\n", 0, match.start()) + 1, match.start()) % 2:
            at = match.end()
            continue
        name = match[1] or match[2]
        if name in ("if", "else", "switch", "for"):
            opening = text.find("{", match.end())
            if opening < 0:
                break
            inside, at = balanced(text, opening)
            found.append(Call("if", text[match.end() : opening], calls(inside, line + text.count("\n", 0, opening)), [], begin))
            continue
        arguments, closures, end = tail(text, match.end())
        modifiers = []
        while step := MODIFIER.match(text, end):
            inside, blocks, end = tail(text, step.end())
            modifiers.append((step[1], inside))
        content = [call for block in closures for call in calls(block, begin)]
        found.append(Call(name, arguments, content, modifiers, begin))
        at = max(end, match.end())
    return found


@dataclasses.dataclass(frozen=True)
class Expectation:
    kind: str
    where: str
    what: str
    value: tuple


class Reader:
    """Reads the source of one release."""

    def __init__(self, ios, port=portmap.PORT):
        self.ios, self.port = ios, port
        self.keys = json.loads((ios / "HealthLog/Resources/Localizable.xcstrings").read_text(encoding="utf-8"))["strings"]
        self.android = json.loads((port / "strings-android.json").read_text(encoding="utf-8")) if (port / "strings-android.json").is_file() else {}
        design = ios / tokens.SWIFT
        self.roles = json.loads((port / "vectors/values/tokens.json").read_text(encoding="utf-8"))["roles"]
        self.fonts = {name: (style, weight) for name, style, weight in re.findall(
            r"static let (hl\w+) = Font\.system\(\.(\w+)(?:, weight: \.(\w+))?\)", (design / "Tokens.swift").read_text(encoding="utf-8"))}
        self.measures = {}
        for file, enums in tokens.FILES.items():
            swift = (design / file).read_text(encoding="utf-8")
            for enum in enums:
                for name, _, expression in tokens.members(swift, enum):
                    self.measures[f"{enum}.{name}"] = expression
        # The captures stand in light and in dark, never in higher contrast.
        self.colors = {
            name: tuple(tuple(rgb) + (round(alpha * 255),) for rgb, alpha in (looks[False, False], looks[True, False]))
            for name, looks in tokens.color_sets(ios).items()
        }

    def measure(self, text):
        """`HLSpace.md`, `12` or `HLSpace.md + 4` as a number, None for anything else."""
        text = text.strip()
        for _ in range(4):
            text = re.sub(r"\b(?:HL\w+)\.\w+\b", lambda m: self.measures.get(m[0], m[0]), text)
        return round(eval(text), 2) if re.fullmatch(r"[\d.\s+*/()-]+", text) and re.search(r"\d", text) else None  # noqa: S307

    def color(self, text):
        """(light, dark) of a colour that is one of the catalogue."""
        for _ in range(4):
            if name := re.fullmatch(r'Color\("(\w+)", bundle: \.main\)', text):
                return self.colors.get(name[1])
            if text not in self.measures:
                return None
            text = self.measures[text]
        return None

    def texts(self, key, language):
        """How a key reads, as a pattern: a placeholder stands for anything."""
        table = self.android.get(key)
        value = table.get(language) if isinstance(table, dict) else None
        if value is None:
            unit = self.keys.get(key, {}).get("localizations", {}).get(language, {}).get("stringUnit")
            value = unit["value"] if unit else key if language == "en" else None
        return None if value is None or source.PLACEHOLDER.search(value) or "\\(" in value else tree.words(value)

    def style(self, modifiers, around):
        """(size, weight, colour) after the modifiers of a text; None where the source does not say it here."""
        size, weight, color = around
        for name, arguments in modifiers:
            if name == "hlText":
                match = re.fullmatch(r"\s*\.(\w+)(, status: .*)?", arguments, re.S)
                role = self.roles.get(match[1]) if match else None
                if not role:
                    return None
                size, weight = SIZES[role["style"]], WEIGHTS[role["weight"]]
                color = None if match[2] else self.color(f"HLText.{role['tone']}")
            elif name == "font":
                match = re.fullmatch(r"\s*(?:Font)?\.(hl\w+)((?:\.\w+(?:\([^)]*\))?)*)\s*", arguments)
                if not match or match[1] not in self.fonts:
                    return None
                style, own = self.fonts[match[1]]
                size, weight = SIZES[style], WEIGHTS[own or ("semibold" if style == "headline" else "regular")]
                if heavier := re.search(r"\.weight\(\.(\w+)\)", match[2]):
                    weight = WEIGHTS[heavier[1]]
            elif name in ("bold", "fontWeight"):
                heavier = re.fullmatch(r"\s*\.(\w+)\s*", arguments)
                weight = 700 if name == "bold" else WEIGHTS.get(heavier[1]) if heavier else None
            elif name == "foregroundStyle":
                color = self.color(arguments.strip())
        return size, weight, color

    def key(self, call):
        """The key of `Text("key")` and `Text(String(localized: "key"))`."""
        match = re.fullmatch(r'\s*(?:String\(localized: )?"((?:[^"\\]|\\.)*)"\)?\s*', call.arguments) if call.name == "Text" else None
        return match[1] if match and match[1] in self.keys else None

    def title(self, call):
        """The key of the title of a building block, and the modifiers the block puts on it."""
        label, modifiers = BLOCKS.get(call.name, ("", None))
        if modifiers is None:
            return None, None
        match = re.search(rf'(?:\b{label}: ?|, )"((?:[^"\\]|\\.)+)"' if label else r'^\s*"((?:[^"\\]|\\.)+)"', call.arguments)
        rank = re.search(r"\brank: \.area\b", call.arguments)
        return (match[1], [("hlText", ".areaHeader")] if rank else modifiers) if match and match[1] in self.keys else (None, None)

    def identifier(self, call):
        for name, arguments in call.modifiers:
            if name == "accessibilityIdentifier" and (match := re.fullmatch(r'\s*"([^"\\]+)"\s*', arguments)):
                return match[1]
        return None

    def expectations(self, path):
        """What the views of one Swift file say outright."""
        swift = source.shipped((self.ios / path).read_text(encoding="utf-8"))
        where, found = pathlib.PurePath(path).stem, []

        def visit(call, around, seen):
            style = self.style(call.modifiers, around)
            key = self.key(call)
            if key:
                # A text without a style of its own takes the one around the function it stands in, which nobody sees here.
                shrinks = any(name == "minimumScaleFactor" for name, _ in call.modifiers)
                size, weight, color = (style if style else (None, None, None))
                found.append(Expectation("font", where, key, (None if shrinks else size, weight)))
                found.append(Expectation("color", where, key, color or ()))
            title, modifiers = self.title(call)
            if title:
                size, weight, color = self.style(modifiers, (None, None, None))
                if re.search(r"\.destructive\b|[tT]int", call.arguments):
                    color = None
                found.append(Expectation("font", where, title, (size, weight)))
                found.append(Expectation("color", where, title, color or ()))
            if identifier := self.identifier(call):
                before = call.modifiers[: [n for n, _ in call.modifiers].index("accessibilityIdentifier")]
                heights = [(label, self.measure(value)) for name, arguments in before if name == "frame"
                           for label, value in re.findall(r"\b(minHeight|height): ([^,)]+)", arguments)]
                inset = any(name in ("padding", "scaleEffect") for name, _ in before)
                if call.name == "HLButton" and not re.search(r"variant: (?!\.\w)|size: (?!\.\w)", call.arguments):
                    size = re.search(r"\bsize: \.(\w+)", call.arguments)
                    restrained = "variant: .restrained" in call.arguments
                    heights = [("minHeight", self.measure(BUTTONS["compact" if restrained else size[1] if size else "regular"]))]
                if heights and heights[-1][1] and not inset:
                    found.append(Expectation("height", where, identifier, heights[-1]))
            if call.name in ("VStack", "LazyVStack"):
                spacing = re.search(r"\bspacing: ([^,)]+)", call.arguments)
                gap = self.measure(spacing[1]) if spacing else None
                if gap is not None:
                    names = [self.anchor(child) for child in call.content]
                    for above, below in zip(names, names[1:]):
                        if above and below and above != below:
                            found.append(Expectation("gap", where, f"{above} | {below}", (gap,)))
            for child in call.content:
                visit(child, style or (None, None, None), seen)

        for call in calls(swift):
            visit(call, (None, None, None), set())
        return found

    def anchor(self, call):
        """Something with one frame that can be found again: a text without room around it, or an identifier set last."""
        if any(name in ("padding", "offset", "overlay", "frame") and "maxWidth" not in arguments for name, arguments in call.modifiers):
            return None
        identifier = self.identifier(call)
        return self.key(call) or (f"#{identifier}" if identifier else None)


def read(ios, port=portmap.PORT, modules=None):
    """{(kind, what): [Expectation]} of every ported file. A text that is said in several styles may have any of them.

    With [modules] only the words all of whose pages stand in them, and that no other key says as well: on a page
    that has no capture nobody can tell which of the two is meant.
    """
    reader, found, elsewhere = Reader(ios, port), collections.defaultdict(list), set()
    for path, row in portmap.read_rows(port).items():
        if row["status"] == "ported" and (ios / path).is_file():
            away = modules is not None and not {target.split("/src/")[0] for target in row["kotlin"].split(",")} <= modules
            for expectation in reader.expectations(path):
                found[expectation.kind, expectation.what].append(expectation)
                if away and expectation.kind in ("font", "color"):
                    elsewhere.add((expectation.kind, expectation.what))
    if modules is not None:
        for language in PLAIN.values():
            said = collections.Counter(filter(None, (reader.texts(key, language) for key in {*reader.keys, *reader.android})))
            elsewhere |= {word for word in found if word[0] in ("font", "color") and said[reader.texts(word[1], language)] > 1}
    for word in elsewhere:
        del found[word]
    return reader, found


def modules_of(folder):
    """The modules whose captures lie below [folder]."""
    return {path.relative_to(folder).as_posix().split("/build/")[0] for path in pathlib.Path(folder).glob("**/build/outputs/captures")}


def shade(text):
    return tuple(int(text[i : i + 2], 16) for i in (2, 4, 6, 0))


def close(one, other):
    return all(abs(a - b) <= 2 for a, b in zip(one, other))


def problems_in(screen, variant, reader, found, fitting=None):
    """(kind, what, expected, found, where) of one capture. `screen` is the JSON beside the picture.

    `fitting` collects what was found as expected. A word also stands elsewhere, as the title of the bar or on a
    button, so a text is only wrong when no capture shows it in the style its source names.
    """
    fitting = set() if fitting is None else fitting
    language, look, by_text = PLAIN[variant], variant == "englishDark", collections.defaultdict(list)
    for entry in screen["texts"]:
        by_text[tree.words(entry["text"])].append(entry)
    by_id = collections.defaultdict(list)
    for entry in screen["elements"]:
        if entry.get("id"):
            by_id[entry["id"]].append(entry)

    def frames(name):
        """Of an identifier, "#sync.now", or of a text by its key."""
        return [e["frame"] for e in (by_id.get(name[1:], []) if name[0] == "#" else by_text.get(reader.texts(name, language), []))]

    for (kind, what), said in found.items():
        where = ", ".join(dict.fromkeys(e.where for e in said))
        if kind in ("font", "color"):
            entries = by_text.get(reader.texts(what, language) or "\0", [])
            values = [e.value for e in said]
            for entry in entries:
                if kind == "font" and "size" in entry and all(None not in v for v in values):
                    if any(abs(entry["size"] - size) < 0.3 and entry.get("weight", 400) == weight for size, weight in values):
                        fitting.add((kind, what, variant))
                    else:
                        yield kind, what, " or ".join(f"{s:g}/{w}" for s, w in dict.fromkeys(values)), f"{entry['size']:g}/{entry.get('weight', 400)}", where
                if kind == "color" and "color" in entry and all(values):
                    if any(close(shade(entry["color"]), pair[look]) for pair in values):
                        fitting.add((kind, what, variant))
                    else:
                        yield kind, what, " or ".join("%02X%02X%02X/%d" % pair[look] for pair in dict.fromkeys(values)), entry["color"], where
        elif kind == "height":
            for frame in frames(f"#{what}"):
                height = frame["height"]
                if any(height >= least - SLACK if label == "minHeight" else abs(height - least) <= SLACK for label, least in (e.value for e in said)):
                    fitting.add((kind, what, variant))
                else:
                    yield kind, what, " or ".join(f"{label} {least:g}" for label, least in dict.fromkeys(e.value for e in said)), f"{height:g}", where
        else:
            above, below = (frames(name) for name in what.split(" | "))
            # Shown twice, nobody can say which belongs to which.
            if len(above) == len(below) == 1:
                gap = below[0]["y"] - above[0]["y"] - above[0]["height"]
                if any(abs(gap - e.value[0]) <= SLACK for e in said):
                    fitting.add((kind, what, variant))
                else:
                    yield kind, what, " or ".join(f"{e.value[0]:g}" for e in said), f"{gap:.1f}", where


def check(ios, folder, port=portmap.PORT, partly=False):
    reader, found = read(ios, port, modules_of(folder) if partly else None)
    accepted, wrong, looked, fitting = treediff.table("accepted"), collections.defaultdict(list), 0, set()
    for path in sorted(pathlib.Path(folder).glob("**/captures/*/*.json")):
        if path.stem not in PLAIN or OF_NO_SCREEN.match(path.parent.name):
            continue
        looked += 1
        for kind, what, expected, here, where in problems_in(tree.load(path), path.stem, reader, found, fitting):
            if not any(treediff.fits(row, path.parent.name, path.stem, treediff.Difference(kind, what)) for row in accepted):
                wrong[kind, what, expected, here, where].append(f"{path.parent.name}/{path.stem}")
    lines = [f"{where}: {kind} of {what!r}: {expected} in Swift, {here} here ({places[0]}{f' and {len(places) - 1} more' if len(places) > 1 else ''})"
             for (kind, what, expected, here, where), places in sorted(wrong.items(), key=str)
             if kind in ("height", "gap") or not any((kind, what, place.rsplit("/", 1)[1]) in fitting for place in places)]
    counts = collections.Counter(kind for kind, _ in found)
    seen = collections.Counter(kind for kind, _ in {(kind, what) for kind, what, _ in fitting})
    return lines, (f"{looked} captures held against {', '.join(f'{n} {kind}s' for kind, n in counts.items())} of the Swift source: "
                   f"{', '.join(f'{n} {kind}s' for kind, n in sorted(seen.items()))} stand as it says, {len(lines)} differ")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    parser.add_argument("command", choices=["check", "list"])
    parser.add_argument("captures", nargs="?", default=portmap.PORT.parent)
    parser.add_argument("--partly", action="store_true")
    options = parser.parse_args()
    if options.command == "list":
        for (kind, what), said in sorted(read(options.ios)[1].items()):
            for e in said:
                print("\t".join((kind, e.where, what, " ".join(map(str, e.value)))))
        return
    lines, figures = check(options.ios, options.captures, partly=options.partly)
    print("\n".join([*lines, figures]))
    sys.exit(bool(lines))


if __name__ == "__main__":
    main()
