#!/usr/bin/env python3
"""Turns the iOS design tokens into Kotlin.

    tokens.py --ios DIR            writes the Kotlin files below
    tokens.py --ios DIR --check    what CI runs: fails when one is out of date
    tokens.py --ios DIR --probe    Swift program that prints every value, for port/vectors/tokens.sh

Colours come from the asset catalogue and Tokens*.swift, measures from
Tokens+Layout.swift and HLLayout.swift, the text roles from HLTextRole.swift.
A declaration this script cannot read stops it: no token is left out in silence.
"""

import argparse
import json
import pathlib
import re
import sys

import source

ROOT = pathlib.Path(__file__).resolve().parent.parent
TARGET = ROOT / "designsystem/src/main/kotlin/dev/healthlog/android/designsystem"
SWIFT = "HealthLog/DesignSystem"
# Swift file: the enums whose members are plain values. What else the file
# holds is transferred by hand into the file named in map.tsv.
FILES = {
    "Tokens.swift": ["HLColor", "HLIconSize"],
    "Tokens+Charts.swift": ["HLChartStyle", "HLChartTints", "HLChartGrid"],
    "Tokens+Layout.swift": ["HLSpace", "HLHitTarget", "HLRadius"],
    "Tokens+Surfaces.swift": ["HLSurface", "HLAccent", "HLText"],
    "HLLayout.swift": ["HLLayout"],
}
# Numbers that are no length: Swift Charts counts a point as an area in square points.
PLAIN = {"pointSymbolSize", "scatterSymbolSize", "latestPointSymbolSize"}
# Values with a type of their own, transferred by hand.
BY_HAND = {
    "aiHeroGradient": "a list of colours in Tokens+Gradients.kt",
    "pageInsets": "PaddingValues in HLLayout+Insets.kt",
    "sidebarWidth": "the sidebar of a wide iPad window, one column here",
    "sidebarBesideMinimum": "see sidebarWidth",
}
# Lines a generated file ends with.
NOTES = {
    "Tokens+Surfaces.swift": "// omitted: hlBackground, hlBackgroundElevated, hlSurface, hlSurfaceElevated: second names of values in HLColor",
}
MEMBER = re.compile(
    r"public static (let|var) (\w+)(?:: (\w+|\[\w+\]))?\s*(?:= *(.+?)|\{\s*(.+?)\s*\})\s*(?=\n\s*(?:public|static|///|//|$|\}))", re.S)


def block(text, name):
    """The body of `enum name { … }`."""
    start = re.search(rf"enum {name}\b[^{{]*\{{", text).end()
    depth, at = 1, start
    while depth:
        depth += (text[at] == "{") - (text[at] == "}")
        at += 1
    return text[start : at - 1]


def members(swift, name):
    """(name, type, expression) for each value of an enum, in order."""
    body = block(source.strip(swift), name)
    wanted = [m[1] for m in re.finditer(r"static (?:let|var) (\w+)", body)]
    found = [(m[2], m[3], re.sub(r"\s+", " ", m[4] or m[5])) for m in MEMBER.finditer(body + "\n")]
    if [f[0] for f in found] != wanted:
        sys.exit(f"{name}: cannot read {sorted(set(wanted) - {f[0] for f in found})}")
    return found


def color(expression):
    """A Swift colour expression in Kotlin."""
    text = re.sub(r'Color\("(\w+)", bundle: \.main\)', r"HLColorAssets.\1.color", expression)
    text = re.sub(r"Color\(hex: 0x([0-9A-F]{6})\)", r"Color(hex = 0x\1)", text)
    text = re.sub(r"Color\(red: ([\d.]+), green: ([\d.]+), blue: ([\d.]+)\)", r"Color(red = \1f, green = \2f, blue = \3f)", text)
    text = text.replace("Color.white", "Color.White").replace("Color.black", "Color.Black")
    if ternary := re.fullmatch(r"(\w+) \? (\w+) : (\w+)", text):
        text = "if ({}) {} else {}".format(*ternary.groups())
    return text


def is_color(kind, expression):
    return kind == "Color" or kind is None and re.search(r"Color|HLText|HLSurface", expression) is not None


def kotlin_value(enum, name, kind, expression):
    if name in BY_HAND:
        return f"    // omitted: {name}: {BY_HAND[name]}"
    if is_color(kind, expression):
        return f"    val {name}: Color get() = {color(expression)}"
    if expression in ("true", "false"):
        return f"    const val {name} = {expression}"
    if kind == "Double" or name in PLAIN:
        return f"    const val {name} = {float(expression)}f"
    if kind == "[CGFloat]":
        return f"    val {name}: List<Dp> = listOf({', '.join(v.strip() + '.dp' for v in expression.strip('[]').split(','))})"
    if kind == "CGFloat":
        number = re.fullmatch(r"\d+(\.\d+)?", expression)
        return f"    val {name}: Dp = {expression + '.dp' if number else expression}"
    sys.exit(f"{enum}.{name}: no rule for {kind} = {expression}")


HEAD = "// Written by port/tokens.py from {}. Do not edit.\npackage dev.healthlog.android.designsystem\n\n"


def token_file(ios, file):
    swift = (ios / SWIFT / file).read_text()
    objects = []
    for enum in FILES[file]:
        lines = [kotlin_value(enum, *member) for member in members(swift, enum)]
        objects.append(f"object {enum} {{\n" + "\n".join(lines) + "\n}\n")
    body = "\n".join(objects)
    imports = [line for word, line in (
        (r"\bColor\b", "import androidx.compose.ui.graphics.Color"),
        (r"\bDp\b", "import androidx.compose.ui.unit.Dp"),
        (r"\.dp\b", "import androidx.compose.ui.unit.dp"),
        # Swift writes "2 * pageMargin"; a number times a length is an extension here.
        (r"\b\d \* \w", "import androidx.compose.ui.unit.times"),
    ) if re.search(word, body)]
    return HEAD.format(file) + "\n".join(imports) + "\n\n" + body + ("\n" + NOTES[file] + "\n" if file in NOTES else "")


def channel(value):
    return int(value, 16) if value.startswith("0x") else round(float(value) * 255)


def color_sets(ios):
    """{name: {(dark, high contrast): ARGB}}."""
    sets = {}
    for path in sorted((ios / "HealthLog/Resources/Assets.xcassets").rglob("*.colorset/Contents.json")):
        values = {}
        for entry in json.loads(path.read_text())["colors"]:
            looks = {(a["appearance"], a["value"]) for a in entry.get("appearances", [])}
            c = entry["color"]
            if c["color-space"] != "srgb" or looks - {("luminosity", "dark"), ("contrast", "high")}:
                sys.exit(f"{path}: an appearance or colour space this script does not know")
            p = c["components"]
            # Android keeps alpha as a byte in a colour literal, iOS as a fraction: the fraction is kept.
            values[("luminosity", "dark") in looks, ("contrast", "high") in looks] = ([channel(p[k]) for k in ("red", "green", "blue")], float(p["alpha"]))
        # What a set leaves out is as without the higher contrast, and that as in light.
        values.setdefault((True, False), values[False, False])
        sets[path.parent.name.removesuffix(".colorset")] = values
    return sets


def asset_file(ios):
    def literal(value):
        rgb, alpha = value
        return "Color(hex = 0x{:02X}{:02X}{:02X}{})".format(*rgb, "" if alpha == 1 else f", alpha = {alpha:g}")

    names = {(False, False): "light", (True, False): "dark", (False, True): "lightContrast", (True, True): "darkContrast"}
    lines = [f"    val {name} = HLColorAsset({', '.join(f'{names[look]} = {literal(values[look])}' for look in names if look in values)})" for name, values in color_sets(ios).items()]
    return HEAD.format("Assets.xcassets") + "internal object HLColorAssets {\n" + "\n".join(lines) + "\n}\n"


ROLE = re.compile(r"HLTextRoleSpec\(\s*\.(\w+),\s*\.(\w+),\s*\.(\w+)(.*?)\)\s*(?=case|\})", re.S)


def role_file(ios):
    body = block(source.strip((ios / SWIFT / "HLTextRole.swift").read_text()), "HLTextRole")
    body = body[: body.index("var font")]
    roles = re.findall(r"^\s*case (\w+)\s*$", body, re.M)
    switch, specs = body[body.index("switch self {") :], {}
    for case in re.finditer(r"case ((?:\.\w+(?:, )?)+):\s*" + ROLE.pattern, switch, re.S):
        names, style, weight, tone, rest = re.findall(r"\w+", case[1]), case[2], case[3], case[4], case[5]
        rest = re.sub(r"\s+", " ", rest).strip(" ,")
        arguments = [f"Font.TextStyle.{style}", f"Weight.{weight}", f"Tone.{tone}"]
        for argument in filter(None, (a.strip() for a in rest.split(","))):
            label, value = argument.split(": ")
            value = {"design": "Design." + value.lstrip("."), "digits": value}.get(label, "0.dp" if value == "0" else value)
            arguments.append(f"{'fixedDigits' if label == 'digits' else label} = {value}")
        for name in names:
            specs[name] = ", ".join(arguments)
    if list(specs) != [r for r in roles if r in specs] or set(specs) != set(roles):
        sys.exit(f"HLTextRole: cannot read {sorted(set(roles) ^ set(specs))}")
    cases = "\n".join(f"        HLTextRole.{name} -> HLTextRoleSpec({specs[name]})" for name in roles)
    return HEAD.format("HLTextRole.swift") + (
        "import androidx.compose.ui.unit.dp\nimport dev.healthlog.android.designsystem.HLTextRoleSpec.Design\n"
        "import dev.healthlog.android.designsystem.HLTextRoleSpec.Tone\nimport dev.healthlog.android.designsystem.HLTextRoleSpec.Weight\n\n"
        "enum class HLTextRole {\n" + "\n".join(f"    {name}," for name in roles) + "\n}\n\n"
        "/** What the role sets, at the text size \"Large\". */\nval HLTextRole.spec: HLTextRoleSpec\n    get() = when (this) {\n" + cases + "\n    }\n")


def files(ios):
    yield "HLColorAssets.kt", asset_file(ios)
    yield "HLTextRole+Spec.kt", role_file(ios)
    for file in FILES:
        yield file.replace(".swift", ".kt"), token_file(ios, file)


def probe(ios):
    """A Swift program for the values Swift computes itself."""
    lines = ["import SwiftUI", "", "var measures: [String: Double] = [:]", "var colors: [String: [Float]] = [:]",
             "func rgba(_ c: Color) -> [Float] { let r = c.resolve(in: EnvironmentValues()); return [r.red, r.green, r.blue, r.opacity] }"]
    for file, enums in FILES.items():
        swift = (ios / SWIFT / file).read_text()
        for enum in enums:
            for name, kind, expression in members(swift, enum):
                if name in BY_HAND or expression in ("true", "false") or kind == "[CGFloat]":
                    continue
                if not is_color(kind, expression):
                    lines.append(f'measures["{enum}.{name}"] = Double({enum}.{name})')
                elif re.match(r"Color(\(hex|\(red|\.)", expression):
                    lines.append(f'colors["{enum}.{name}"] = rgba({enum}.{name})')
    lines += [
        "struct Role: Encodable { let style, weight, design, tone: String; let fixedDigits: Bool; let before, after: Double; let isHeading: Bool }",
        "struct Tokens: Encodable { let measures: [String: Double], colors: [String: [Float]], roles: [String: Role] }",
        "let roles = Dictionary(uniqueKeysWithValues: HLTextRole.allCases.map { role in",
        '    (role.rawValue, Role(style: "\\(role.spec.style)", weight: role.spec.weight.rawValue, design: role.spec.design.rawValue,',
        "        tone: role.spec.tone.rawValue, fixedDigits: role.spec.fixedDigits, before: role.spec.before, after: role.spec.after, isHeading: role.isHeading))",
        "})", "let encoder = JSONEncoder()", "encoder.outputFormatting = [.sortedKeys, .prettyPrinted]",
        "print(String(decoding: try! encoder.encode(Tokens(measures: measures, colors: colors, roles: roles)), as: UTF8.self))",
    ]
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--probe", action="store_true")
    options = parser.parse_args()
    if options.probe:
        print(probe(options.ios))
        return
    stale = []
    for name, text in files(options.ios):
        path = TARGET / name
        if not path.is_file() or path.read_text() != text:
            stale.append(name)
            if not options.check:
                path.write_text(text)
    print(("out of date: " if options.check else "written: ") + (", ".join(stale) or "nothing"))
    sys.exit(bool(stale and options.check))


if __name__ == "__main__":
    main()
