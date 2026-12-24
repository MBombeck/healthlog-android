#!/usr/bin/env python3
"""Builds the app's fonts from Inter and Google Sans Flex.

    pip install fonttools==4.60.1
    build.py FOLDER_WITH_INTER_AND_GOOGLE_SANS_FLEX [OUT]

iOS sets its texts in San Francisco, which its licence keeps to Apple's
systems. The app ships two free fonts instead, changed so that a text takes the
room it takes on iOS:

* scaled, so a capital letter is as high as San Francisco's;
* ascent and descent of San Francisco, so a line is as high and its baseline
  sits where it does on iOS;
* figures of equal width change the digits alone, as in San Francisco. Both
  fonts also widen the hyphen, the point and the space, and "2026-12-19" falls
  apart;
* one file per weight and optical size, only the scripts the app writes.

What is left of the difference is letter spacing, which depends on the size and
therefore stands in Font.kt, computed by measure.swift.

Both licences (SIL OFL 1.1) allow changed versions. The result carries a name
of its own because it no longer is either font.
"""

import hashlib
import pathlib
import sys

from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

FONTS = pathlib.Path(__file__).resolve().parents[2] / "designsystem/src/main/res/font"
# google/fonts at ba5b6e57f9ba58c967fbe54dafb5eaa12fcc77c9
SOURCES = {
    "inter.ttf": "ofl/inter/Inter[opsz,wght].ttf",
    "gsf.ttf": "ofl/googlesansflex/GoogleSansFlex[ROND,opsz,slnt,wdth,wght].ttf",
}
# San Francisco on the iPhone, as parts of the font size: UIFont says 11.978, 16.186 and 4.100 at 17 points.
# The Mac's version has other lines (0.9668 and 0.2109), so these do not come from measure.swift.
CAP_HEIGHT, ASCENT, DESCENT = 0.7046, 0.9521, 0.2412
# Latin, Greek, Cyrillic, punctuation, currency, arrows, mathematical signs.
TEXT = [
    (0x20, 0x7E), (0xA0, 0x17F), (0x18F, 0x18F), (0x192, 0x192), (0x1E9E, 0x1E9E), (0x218, 0x21B), (0x2B0, 0x2DD), (0x300, 0x30C),
    (0x370, 0x3FF), (0x400, 0x45F), (0x490, 0x491), (0x2000, 0x206F), (0x2070, 0x209C), (0x20A0, 0x20C0), (0x2100, 0x214F),
    (0x2150, 0x215E), (0x2190, 0x21FF), (0x2200, 0x22FF), (0x25A0, 0x25FF), (0x2713, 0x2717),
]
FIGURES = [(0x20, 0x7E), (0xA0, 0x17F), (0x2000, 0x206F), (0x2070, 0x209C), (0x20A0, 0x20C0), (0x2212, 0x2212), (0x2248, 0x2248), (0x2264, 0x2265)]
WEIGHTS = {"regular": 400, "medium": 500, "semibold": 600, "bold": 700}


def equal_digits_only(font):
    """Takes everything but 0 to 9 out of "tnum". The feature has a lookup of its own in both fonts."""
    table, digits = font["GSUB"].table, {font.getBestCmap()[code] for code in range(0x30, 0x3A)}
    used = {}
    for record in table.FeatureList.FeatureRecord:
        for index in record.Feature.LookupListIndex:
            used.setdefault(index, set()).add(record.FeatureTag)
    for index, features in used.items():
        if "tnum" not in features:
            continue
        if features != {"tnum"}:
            sys.exit(f"the lookup of tnum also serves {features}")
        for subtable in table.LookupList.Lookup[index].SubTable:
            swaps = getattr(subtable, "ExtSubTable", subtable).mapping
            for glyph in set(swaps) - digits:
                del swaps[glyph]


def instance(path, axes, scripts):
    font = instancer.instantiateVariableFont(TTFont(path), axes, inplace=True)
    equal_digits_only(font)
    options = Options()
    # calt turns "->" into an arrow; San Francisco leaves the text alone.
    options.layout_features = ["ccmp", "locl", "mark", "mkmk", "kern", "tnum", "pnum", "case"]
    options.name_IDs, options.notdef_outline, options.glyph_names, options.hinting = [], True, False, False
    subsetter = Subsetter(options)
    subsetter.populate(unicodes=[code for first, last in scripts for code in range(first, last + 1)])
    subsetter.subset(font)
    return font


def adjust(font, family, weight, optical, notice):
    os2, hhea, head = font["OS/2"], font["hhea"], font["head"]
    # A larger em makes every glyph smaller without touching an outline.
    em = round(os2.sCapHeight / CAP_HEIGHT)
    head.unitsPerEm = em
    ascent, descent = round(em * ASCENT), round(em * DESCENT)
    hhea.ascent = os2.sTypoAscender = os2.usWinAscent = ascent
    hhea.descent = os2.sTypoDescender = -descent
    os2.usWinDescent, hhea.lineGap, os2.sTypoLineGap = descent, 0, 0
    os2.fsSelection |= 1 << 7
    os2.usWeightClass = WEIGHTS[weight]
    style = weight.capitalize() + (" Display" if optical else "")
    name = font["name"]
    name.names = []
    for number, text in {
        0: notice, 1: family, 2: style, 3: f"1.0;{family} {style}", 4: f"{family} {style}", 5: "Version 1.0",
        6: f"{family}-{style}".replace(" ", ""), 13: "SIL Open Font License, Version 1.1", 14: "https://openfontlicense.org",
    }.items():
        name.setName(text, number, 3, 1, 0x409)
    font["head"].created = font["head"].modified = 3_849_984_000  # 2026-01-01, so two builds are equal
    font.recalcTimestamp = False


def main():
    source = pathlib.Path(sys.argv[1])
    out = pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else FONTS
    out.mkdir(parents=True, exist_ok=True)
    inter = "Copyright 2020 The Inter Project Authors (https://github.com/rsms/inter), scaled and cut down for HealthLog"
    flex = "Copyright 2015 The Google Sans Flex Authors (https://github.com/googlefonts/googlesans-flex), scaled and cut down for HealthLog"
    for optical, size in {"": 14, "display": 28}.items():
        for weight, value in WEIGHTS.items():
            font = instance(source / "inter.ttf", {"opsz": size, "wght": value}, TEXT)
            adjust(font, "HealthLog Text", weight, optical, inter)
            font.save(out / f"text_{optical + '_' if optical else ''}{weight}.ttf")
    # San Francisco Rounded is only set in bold. At these widths figures of equal width take the room they take there.
    for optical, size, width in (("", 17, 102), ("display", 30, 101)):
        font = instance(source / "gsf.ttf", {"opsz": size, "wght": 700, "ROND": 100, "wdth": width, "slnt": 0}, FIGURES)
        adjust(font, "HealthLog Rounded", "bold", optical, flex)
        font.save(out / f"rounded_{optical + '_' if optical else ''}bold.ttf")
    for path in sorted(out.glob("*.ttf")):
        print(path.name, path.stat().st_size, hashlib.sha256(path.read_bytes()).hexdigest()[:16])


if __name__ == "__main__":
    main()
