#!/usr/bin/env python3
"""Turns map.txt into the symbols the app draws.

    pip install fonttools==4.60.1
    build.py MaterialSymbolsRounded.ttf     writes res/raw/hl_symbols.txt
    build.py --check                        what CI runs: every name has a line, every name used in Kotlin is there

The font is Material Symbols Rounded (Apache 2.0), google/material-design-icons
at 10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7, variablefont/. One line per symbol and
weight: Apple name, weight, frame on iOS (width, height, baseline, in parts of
the text size), the drawn part of that frame (left, top, right, bottom), the
drawn part of the path, and the path.
"""

import json
import math
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).resolve().parent
TARGET = HERE.parents[1] / "designsystem/src/main/res/raw/hl_symbols.txt"
WEIGHTS = {"regular": 400, "medium": 500, "semibold": 600, "bold": 700}


def read_map():
    rows = {}
    for line in (HERE / "map.txt").read_text().splitlines():
        if line and line[0] != "#":
            name, symbol, *rest = (cell.strip() for cell in line.split("|"))
            if name in rows or rest not in ([], ["fill"]):
                sys.exit(f"map.txt: {line}")
            rows[name] = (symbol, bool(rest))
    return rows


def ring(parts, share, stroke):
    """A circle of `parts` arcs, each filling `share` of its room. Butt ends."""
    path, outer, inner = [], 400, 400 - stroke
    for i in range(parts):
        a, b = (2 * math.pi * (i + side * share / 2) / parts for side in (-1, 1))
        points = [(480 + r * math.sin(t), 480 - r * math.cos(t)) for r, t in ((outer, a), (outer, b), (inner, b), (inner, a))]
        (x1, y1), (x2, y2), (x3, y3), (x4, y4) = points
        path.append(f"M{x1:.0f} {y1:.0f}A{outer} {outer} 0 0 1 {x2:.0f} {y2:.0f}L{x3:.0f} {y3:.0f}A{inner} {inner} 0 0 0 {x4:.0f} {y4:.0f}Z")
    return "".join(path), (80, 80, 880, 880)


def dots(count, radius):
    path = []
    for i in range(count):
        x, y = 480 + 360 * math.sin(2 * math.pi * i / count), 480 - 360 * math.cos(2 * math.pi * i / count)
        path.append(f"M{x - radius:.0f} {y:.0f}a{radius} {radius} 0 1 0 {2 * radius} 0a{radius} {radius} 0 1 0 {-2 * radius} 0Z")
    return "".join(path), (120 - radius, 120 - radius, 840 + radius, 840 + radius)


# Plain shapes Material Symbols lacks.
OWN = {
    "own:dashed_circle": lambda weight: ring(12, 0.62, weight // 6),
    "own:dotted_circle": lambda weight: dots(16, weight // 12),
    "own:rhombus": lambda weight: ("M480 80L880 480L480 880L80 480Z", (80, 80, 880, 880)),
}


def tidy(path):
    """The font keeps points that lie on top of each other; drop what draws nothing."""
    contours = []
    for contour in filter(None, path.split("M")):
        commands, at = [], None
        for letter, numbers in re.findall(r"([A-Z])([^A-Z]*)", "M" + contour):
            values = numbers.replace(",", " ").split()
            if letter in "HV":
                end = [values[0], at[1]] if letter == "H" else [at[0], values[0]]
            else:
                end = values[-2:] or at
            still = all(v == end[i % 2] for i, v in enumerate(values)) if letter not in "HV" else True
            if letter in "MZ" or end != at or not still:
                commands.append(letter + " ".join(values))
            at = end
        if len(commands) > 2:
            contours.append("".join(commands))
    return "".join(contours)


def when_filled(font):
    """{glyph: glyph} the font swaps once FILL reaches 1. A renderer does this on its own, a reader of outlines has to."""
    table, swaps = font["GSUB"].table, {}
    for record in table.FeatureVariations.FeatureVariationRecord:
        for change in record.FeatureTableSubstitution.SubstitutionRecord:
            for index in change.Feature.LookupListIndex:
                for subtable in table.LookupList.Lookup[index].SubTable:
                    swaps.update(getattr(subtable, "ExtSubTable", subtable).mapping)
    return swaps


def outlines(font_path, wanted):
    """{(symbol, fill, weight): (path, bounds)} with the y axis pointing down."""
    from fontTools.pens.boundsPen import BoundsPen
    from fontTools.pens.svgPathPen import SVGPathPen
    from fontTools.pens.transformPen import TransformPen
    from fontTools.ttLib import TTFont

    font, found = TTFont(font_path), {}
    code = {name: int(value, 16) for name, value in (
        line.split() for line in font_path.with_suffix(".codepoints").read_text().splitlines())}
    cmap, swaps = font.getBestCmap(), when_filled(font)
    for fill in (0, 1):
        for weight in WEIGHTS.values():
            glyphs = font.getGlyphSet(location={"FILL": fill, "wght": weight, "GRAD": 0, "opsz": 24})
            for symbol in sorted(name for name, filled in wanted if filled == bool(fill)):
                name = cmap[code[symbol]]
                glyph, down = glyphs[swaps.get(name, name) if fill else name], (1, 0, 0, -1, 0, 960)
                pen, bounds = SVGPathPen(glyphs, ntos=lambda v: str(round(v))), BoundsPen(glyphs)
                glyph.draw(TransformPen(pen, down))
                glyph.draw(TransformPen(bounds, down))
                found[symbol, bool(fill), weight] = tidy(pen.getCommands()), bounds.bounds
    return found


USED = re.compile(r'(?:\b(?:Image|Label|HLRowGlyph|HLIconButton|HLIconMenuButton|HLSettingsIconChip|BarButton)\(|\b(?:systemImage|systemName|icon|symbol) = )"([a-z0-9.]+)"')


def used():
    """Symbol names written in Kotlin. A name that is computed is caught by the captures."""
    root = HERE.parents[1]
    for path in sorted(root.glob("**/src/*/kotlin/**/*.kt")):
        yield from ((name, path.relative_to(root)) for name in USED.findall(path.read_text()))


def main():
    rows, metrics = read_map(), json.loads((HERE / "metrics.json").read_text())
    if missing := sorted(set(rows) ^ set(metrics)):
        sys.exit("map.txt and metrics.json differ, run measure.swift: " + ", ".join(missing))
    if sys.argv[1] == "--check":
        built = {line.split("\t")[0] for line in TARGET.read_text().splitlines()}
        if stale := sorted(set(rows) ^ built):
            sys.exit("hl_symbols.txt is out of date: " + ", ".join(stale))
        if unknown := sorted(f"{name} ({path})" for name, path in used() if name not in rows):
            sys.exit("not in map.txt: " + ", ".join(unknown))
        print(f"{len(rows)} symbols")
        return
    drawn = outlines(pathlib.Path(sys.argv[1]), {row for row in rows.values() if not row[0].startswith("own:")})
    lines = []
    for name, (symbol, fill) in sorted(rows.items()):
        for label, weight in WEIGHTS.items():
            path, box = OWN[symbol](weight) if symbol in OWN else drawn[symbol, fill, weight]
            m = metrics[name][label]
            frame = [m["width"], m["height"], m["baseline"], *m["ink"]]
            lines.append("\t".join([name, label, " ".join(f"{v / 100:g}" for v in frame), " ".join(f"{v:g}" for v in box), path]))
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text("\n".join(lines) + "\n")
    print(f"{len(rows)} symbols, {TARGET.stat().st_size} bytes")


if __name__ == "__main__":
    main()
