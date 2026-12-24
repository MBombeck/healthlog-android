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


def circle(x, y, radius, hole=False):
    """Clockwise, or the other way round: then it cuts a hole into what lies around it."""
    side = 0 if hole else 1
    return f"M{x - radius:.0f} {y:.0f}A{radius:.0f} {radius:.0f} 0 1 {side} {x + radius:.0f} {y:.0f}A{radius:.0f} {radius:.0f} 0 1 {side} {x - radius:.0f} {y:.0f}Z"


def turned(points, angle, x, y):
    """Points around (0, 0), turned by `angle` degrees and moved to (x, y)."""
    a = math.radians(angle)
    return [(x + px * math.cos(a) - py * math.sin(a), y + px * math.sin(a) + py * math.cos(a)) for px, py in points]


def half(length, radius, angle, x, y, hole=False):
    """Half a capsule: straight at the end that points to (x, y), round at the other one."""
    corners = turned([(0, -radius), (length - radius, -radius), (length - radius, radius), (0, radius)], angle, x, y)
    if hole:
        corners = [corners[3], corners[2], corners[1], corners[0]]
    (ax, ay), (bx, by), (cx, cy), (dx, dy) = corners
    return f"M{ax:.0f} {ay:.0f}L{bx:.0f} {by:.0f}A{radius:.0f} {radius:.0f} 0 0 {0 if hole else 1} {cx:.0f} {cy:.0f}L{dx:.0f} {dy:.0f}Z"


def pills(weight, fill):
    """A capsule that leans to the left, and a round tablet with its groove."""
    gap, stroke = 16 + weight // 25, 34 + weight // 12
    path = []
    for angle in (135, -45):
        step = turned([(gap, 0)], angle, 330, 330)[0]
        path.append(half(298, 142, angle, *step))
        if not fill:
            inner = turned([(gap + stroke, 0)], angle, 330, 330)[0]
            path.append(half(298 - stroke * 2, 142 - stroke, angle, *inner, hole=True))
    tablet, middle = 218, (782, 638)
    if fill:
        # Two halves of a circle, the groove between them.
        for side in (-1, 1):
            edge = side * gap
            reach = math.sqrt(tablet ** 2 - edge ** 2)
            left, right = middle[0] - reach, middle[0] + reach
            start, end = (left, right) if side < 0 else (right, left)
            path.append(f"M{start:.0f} {middle[1] + edge:.0f}A{tablet} {tablet} 0 0 1 {end:.0f} {middle[1] + edge:.0f}Z")
    else:
        path += [circle(*middle, tablet), circle(*middle, tablet - stroke, hole=True)]
        across = tablet - stroke // 2
        path.append(f"M{middle[0] - across} {middle[1] - stroke // 2}H{middle[0] + across}V{middle[1] + stroke // 2}H{middle[0] - across}Z")
    return "".join(path), (18, 18, 1000, 856)


def house(weight):
    """A roof that reaches past the walls, a chimney and an open door."""
    roof = 64 + weight // 12
    path = (
        # The roof: one band with round ends.
        f"M47 {425 - roof // 3}L455 36Q500 -8 545 36L953 {425 - roof // 3}Q985 {458 - roof // 3} 953 {492 - roof // 3}Q920 520 886 {492 - roof // 3}"
        f"L500 {36 + roof}L114 {492 - roof // 3}Q80 520 47 {492 - roof // 3}Q15 {458 - roof // 3} 47 {425 - roof // 3}Z"
        # The chimney stands in the band.
        "M742 85Q742 62 765 62H843Q866 62 866 85V330L742 212Z"
    )
    # The walls keep their distance from the roof; the door is open to the ground.
    wall = 74 + roof
    path += (
        f"M500 {wall + 48}L842 {wall + 374}V790Q842 875 757 875H612V640Q612 612 584 612H416Q388 612 388 640V875H243Q158 875 158 790V{wall + 374}Z"
    )
    return path, (0, 0, 1000, 875)


def spark(x, y, width, height):
    """A star with four points, thin where they meet."""
    waist = 0.16
    points = [(x, y - height), (x + width, y), (x, y + height), (x - width, y)]
    path = f"M{x} {y - height}"
    for (ax, ay), (bx, by) in zip(points, points[1:] + points[:1]):
        first = (ax + (x - ax) * (1 - waist * 0.7), ay + (y - ay) * (1 - waist * 0.7))
        second = (bx + (x - bx) * (1 - waist * 0.7), by + (y - by) * (1 - waist * 0.7))
        # The two arms come close to the middle and do not touch it.
        near = lambda p, c, far: p if abs(p - c) > 1 else c + (far - c) * waist
        first = (near(first[0], x, bx), near(first[1], y, by))
        second = (near(second[0], x, ax), near(second[1], y, ay))
        path += f"C{first[0]:.0f} {first[1]:.0f} {second[0]:.0f} {second[1]:.0f} {bx} {by}"
    return path + "Z"


def sparkles(weight):
    grow = weight // 100
    return spark(600, 800, 384 + grow, 412 + grow) + spark(196, 412, 178 + grow, 188 + grow) + spark(468, 128, 112 + grow, 122 + grow), (0, 0, 1000, 1228)


def sliders(weight):
    """Three lines, each with a ring to push along it."""
    line, radius = 34 + weight // 25, 128 + weight // 40
    path = []
    for y, x in ((170, 680), (490, 320), (810, 680)):
        for start, end, round_left in ((line, x - radius + 20, True), (x + radius - 20, 1000 - line, False)):
            if round_left:
                path.append(f"M{end:.0f} {y - line}V{y + line}H{start:.0f}A{line} {line} 0 0 1 {start:.0f} {y - line}Z")
            else:
                path.append(f"M{start:.0f} {y + line}V{y - line}H{end:.0f}A{line} {line} 0 0 1 {end:.0f} {y + line}Z")
        path += [circle(x, y, radius), circle(x, y, radius - line - 8, hole=True)]
    return "".join(path), (0, 170 - radius, 1000, 810 + radius)


def rounded(points, radius):
    """A shape with straight sides and round corners, in the order of its points."""
    path = []
    for i, (x, y) in enumerate(points):
        ends = []
        for ox, oy in (points[i - 1], points[(i + 1) % len(points)]):
            share = radius / math.dist((x, y), (ox, oy))
            ends.append((x + (ox - x) * share, y + (oy - y) * share))
        (ax, ay), (bx, by) = ends
        path.append(f"{'L' if i else 'M'}{ax:.0f} {ay:.0f}Q{x:.0f} {y:.0f} {bx:.0f} {by:.0f}")
    return "".join(path) + "Z"


def bar(ax, ay, bx, by, radius):
    """A line with round ends."""
    length = math.dist((ax, ay), (bx, by))
    nx, ny = (by - ay) / length * radius, -(bx - ax) / length * radius
    return (
        f"M{ax + nx:.0f} {ay + ny:.0f}L{bx + nx:.0f} {by + ny:.0f}A{radius:.0f} {radius:.0f} 0 0 1 {bx - nx:.0f} {by - ny:.0f}"
        f"L{ax - nx:.0f} {ay - ny:.0f}A{radius:.0f} {radius:.0f} 0 0 1 {ax + nx:.0f} {ay + ny:.0f}Z"
    )


def check(weight):
    """A short line down and a long one up, steeper than the one of Material Symbols."""
    r = 24 + weight / 16
    return bar(r, 600, 330, 1000 - r, r) + bar(330, 1000 - r, 900 - r, r, r), (0, 0, 900, 1000)


def forward_to_end(weight):
    """A triangle that points at a bar."""
    stroke = 62 + weight // 12
    tip = 880
    outside = [(0, 10), (tip, 500), (0, 990)]
    inside = [(stroke, 990 - stroke * 1.75), (tip - stroke * 2.05, 500), (stroke, 10 + stroke * 1.75)]
    bar = [(1000 - stroke, 0), (1000, 0), (1000, 1000), (1000 - stroke, 1000)]
    return rounded(outside, 90) + rounded(inside, 20) + rounded(bar, stroke / 2), (0, 0, 1000, 1000)


def crescent(moon, bite, hole=False):
    """What is left of the disc `moon` once the disc `bite` is taken away, both as (x, y, radius)."""
    (mx, my, mr), (bx, by, br) = moon, bite
    apart = math.dist((mx, my), (bx, by))
    along = (mr ** 2 - br ** 2 + apart ** 2) / (2 * apart)
    across = math.sqrt(mr ** 2 - along ** 2)
    ux, uy = (bx - mx) / apart, (by - my) / apart
    a, b = ((mx + ux * along + side * uy * across, my + uy * along - side * ux * across) for side in (1, -1))
    # From one horn around the back of the moon to the other, and along the bite home. `a` is the upper left one.
    if hole:
        a, b = b, a
    back, home = (0, 1) if not hole else (1, 0)
    return (
        f"M{a[0]:.0f} {a[1]:.0f}A{mr:.0f} {mr:.0f} 0 1 {back} {b[0]:.0f} {b[1]:.0f}"
        f"A{br:.0f} {br:.0f} 0 0 {home} {a[0]:.0f} {a[1]:.0f}Z"
    )


def line(points, radius):
    """Straight strokes from point to point, round at the ends and at the corners."""
    return "".join(bar(*a, *b, radius) for a, b in zip(points, points[1:]))


# The signs of the system that are nothing but strokes: as wide, as high and as heavy as on iOS, in thousandths of the
# text size. Measured there: the box, and a horizontal cut through one stroke. Material Symbols draws them a third heavier.
CHEVRON = {400: (480, 850, 128), 500: (500, 870, 163), 600: (520, 890, 191), 700: (540, 910, 224)}
CHEVRONS = {400: (650, 945, 105), 500: (690, 985, 126), 600: (710, 1012, 141), 700: (740, 1050, 157)}
CROSS = {400: (780, 124), 500: (790, 155), 600: (790, 176), 700: (810, 203)}
PLUS = {400: (810, 88), 500: (820, 108), 600: (830, 126), 700: (840, 148)}


def radius_of(cut, across, along):
    """Half the thickness of a stroke that runs `across` by `along` and is `cut` wide when cut level."""
    return cut * along / math.hypot(across, along) / 2


def chevron(direction):
    def draw(weight, fill):
        width, height, cut = CHEVRON[weight]
        r = 50
        for _ in range(8):
            r = radius_of(cut, width - 2 * r, height / 2 - r)
        points = [(width - r, r), (r, height / 2), (width - r, height - r)]
        turned_to = {
            "left": lambda x, y: (x, y), "right": lambda x, y: (width - x, y),
            "up": lambda x, y: (y, x), "down": lambda x, y: (y, width - x),
        }[direction]
        box = (0, 0, width, height) if direction in ("left", "right") else (0, 0, height, width)
        return line([turned_to(x, y) for x, y in points], r), box
    return draw


def chevrons(weight, fill):
    """One up, one down: the sign of a menu that chooses."""
    width, height, cut = CHEVRONS[weight]
    r = 45
    for _ in range(8):
        r = radius_of(cut, width / 2 - r, (width / 2 - r) * 1.25)
    rise = (width / 2 - r) * 1.25
    up = [(r, r + rise), (width / 2, r), (width - r, r + rise)]
    return line(up, r) + line([(x, height - y) for x, y in up], r), (0, 0, width, height)


def cross(weight, fill):
    side, cut = CROSS[weight]
    r = radius_of(cut, 1, 1)
    return bar(r, r, side - r, side - r, r) + bar(side - r, r, r, side - r, r), (0, 0, side, side)


def plus(weight, fill):
    side, stroke = PLUS[weight]
    r = stroke / 2
    return bar(side / 2, r, side / 2, side - r, r) + bar(r, side / 2, side - r, side / 2, r), (0, 0, side, side)


def moon_zzz(weight, fill):
    """A crescent and the three letters of somebody asleep, larger the further they rise."""
    stroke = 50 + weight // 12
    moon, bite = (392, 748, 392), (600, 540, 330)
    path = [crescent(moon, bite)]
    if not fill:
        path.append(crescent((moon[0], moon[1], moon[2] - stroke), (bite[0], bite[1], bite[2] + stroke), hole=True))
    for x, y, size in ((436, 560, 190), (572, 296, 226), (710, 0, 270)):
        r = size * (0.055 + weight / 11000)
        left, right, top, bottom = x + r, x + size - r, y + r, y + size - r
        path.append(line([(left, top), (right, top), (left, bottom), (right, bottom)], r))
    return "".join(path), (0, 0, 980, 1140)


def clock_badge(weight, fill):
    """A clock that makes room at the lower right for a disc with an exclamation mark."""
    stroke, r = 50 + weight // 12, 25 + weight / 24
    cx, cy, radius = 500, 510, 500
    bx, by, badge, gap = 950, 780, 240, 62
    # The ring stops where the free space around the disc begins.
    middle = radius - stroke / 2
    apart = math.dist((cx, cy), (bx, by))
    towards = math.atan2(by - cy, bx - cx)
    open_to = math.acos((middle ** 2 + apart ** 2 - (badge + gap) ** 2) / (2 * middle * apart))
    start, end = towards + open_to, towards - open_to
    at = lambda angle, distance: (cx + distance * math.cos(angle), cy + distance * math.sin(angle))
    (ax, ay), (dx, dy), (ex, ey), (fx, fy) = at(start, radius), at(end, radius), at(end, radius - stroke), at(start, radius - stroke)
    path = (
        f"M{ax:.0f} {ay:.0f}A{radius} {radius} 0 1 1 {dx:.0f} {dy:.0f}L{ex:.0f} {ey:.0f}"
        f"A{radius - stroke} {radius - stroke} 0 1 0 {fx:.0f} {fy:.0f}Z"
    )
    path += line([(cx, cy - 290), (cx, cy + 10), (cx + 130, cy + 130)], r)
    path += circle(bx, by, badge) + circle(bx, by + 118, 30 + weight // 40, hole=True)
    half_width = 24 + weight // 40
    # The stroke of the mark is a hole as well, so it runs the other way round.
    path += f"M{bx - half_width} {by - 130}V{by + 24}A{half_width} {half_width} 0 0 0 {bx + half_width} {by + 24}V{by - 130}A{half_width} {half_width} 0 0 0 {bx - half_width} {by - 130}Z"
    return path, (0, 10, 1190, 1020)


def bolt_heart(weight, fill):
    """A full heart with a lightning bolt cut out of it."""
    heart = (
        "M495 920C468 920 22 640 4 312C-8 128 108 0 262 0C366 0 450 52 495 136C540 52 624 0 728 0"
        "C882 0 998 128 986 312C968 640 522 920 495 920Z"
    )
    bolt = [(560, 176), (330, 500), (478, 500), (430, 754), (662, 422), (514, 422)]
    return heart + rounded(bolt, 14), (4, 0, 986, 920)


def divide(weight, fill):
    """A line between two dots."""
    r, dot = 36 + weight // 25, 74 + weight // 25
    return bar(r, 400, 1000 - r, 400, r) + circle(500, dot, dot) + circle(500, 800 - dot, dot), (0, 0, 1000, 800)


# Plain shapes: what Material Symbols lacks, and the few that carry the
# recognition of the tab bar and the medication card and look different there. Drawn from their idea (a
# house with a chimney, a capsule beside a tablet, three stars, a moon with three z), not from any outline.
OWN = {
    "own:dashed_circle": lambda weight, fill: ring(12, 0.62, weight // 6),
    "own:dotted_circle": lambda weight, fill: dots(16, weight // 12),
    "own:rhombus": lambda weight, fill: ("M480 80L880 480L480 880L80 480Z", (80, 80, 880, 880)),
    "own:house": lambda weight, fill: house(weight),
    "own:pills": pills,
    "own:sparkles": lambda weight, fill: sparkles(weight),
    "own:check": lambda weight, fill: check(weight),
    "own:chevron_left": chevron("left"),
    "own:chevron_right": chevron("right"),
    "own:chevron_up": chevron("up"),
    "own:chevron_down": chevron("down"),
    "own:chevrons": chevrons,
    "own:cross": cross,
    "own:plus": plus,
    "own:moon_zzz": moon_zzz,
    "own:clock_badge": clock_badge,
    "own:bolt_heart": bolt_heart,
    "own:divide": divide,
    "own:sliders": lambda weight, fill: sliders(weight),
    "own:forward_to_end": lambda weight, fill: forward_to_end(weight),
    "own:ellipsis": lambda weight, fill: ("".join(circle(x, 110, 80 + weight // 20) for x in (110, 500, 890)), (30 - weight // 20, 30 - weight // 20, 970 + weight // 20, 190 + weight // 20)),
}


def spelled_out(contour):
    """Every line with its letter: behind an M or an L the pen writes further points without one."""
    for letter, numbers in re.findall(r"([A-Z])([^A-Z]*)", contour):
        values = numbers.replace(",", " ").split()
        if letter in "ML" and len(values) > 2:
            for i in range(0, len(values), 2):
                yield letter if i == 0 else "L", values[i : i + 2]
        else:
            yield letter, values


def tidy(path):
    """The font keeps points that lie on top of each other; drop what draws nothing."""
    contours = []
    for contour in filter(None, path.split("M")):
        commands, at = [], None
        for letter, values in spelled_out("M" + contour):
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


# Material Symbols draws these the same with and without a fill: there is no area to fill.
NO_AREA = {"smoke", "square.and.arrow.down"}


def same_as_filled(rows, lines):
    """Names without "fill" whose drawing is that of the same symbol with it. An outline that lost its inner contour looks like this."""
    drawing = {tuple(cells[:2]): cells[4] for cells in (line.split("\t") for line in lines)}
    solid = {rows[name][0]: name for name in rows if rows[name][1]}
    return sorted({
        name for name, (symbol, fill) in rows.items()
        if not fill and name not in NO_AREA and symbol in solid and f"{name}.fill" in rows and drawing[name, "medium"] == drawing[solid[symbol], "medium"]
    })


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
        if solid := same_as_filled(rows, TARGET.read_text().splitlines()):
            sys.exit("drawn like its filled version: " + ", ".join(solid))
        print(f"{len(rows)} symbols")
        return
    drawn = outlines(pathlib.Path(sys.argv[1]), {row for row in rows.values() if not row[0].startswith("own:")})
    lines = []
    for name, (symbol, fill) in sorted(rows.items()):
        for label, weight in WEIGHTS.items():
            path, box = OWN[symbol](weight, fill) if symbol in OWN else drawn[symbol, fill, weight]
            m = metrics[name][label]
            frame = [m["width"], m["height"], m["baseline"], *m["ink"]]
            lines.append("\t".join([name, label, " ".join(f"{v / 100:g}" for v in frame), " ".join(f"{v:g}" for v in box), path]))
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text("\n".join(lines) + "\n")
    print(f"{len(rows)} symbols, {TARGET.stat().st_size} bytes")


if __name__ == "__main__":
    main()
