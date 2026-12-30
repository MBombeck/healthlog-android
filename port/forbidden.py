#!/usr/bin/env python3
"""Fails when something is in the app that must not be there.

Two kinds of rule. Licence: no Apple fonts, no SF Symbols, no library that
ships them. Sameness: no Material components, and no call that answers
differently from its Swift counterpart without anyone noticing.

A line may carry `// allowed: reason` when a rule does not fit.
"""

import pathlib
import re
import struct
import subprocess
import sys

import source

ROOT = pathlib.Path(__file__).resolve().parent.parent
# "HealthLog ..." are Inter and Google Sans Flex under names of their own, see port/fonts.
FONT_FAMILIES = {"Inter", "Inter Variable", "Google Sans Flex", "HealthLog Text", "HealthLog Rounded"}
ALLOWED = re.compile(r"//\s*allowed:\s*\S")

# :core-sync is the code of the separate sync app as it is there, see its README.
MAIN = r"^(?!testing/|core-sync/).*/src/main/"
LOGIC = r"^(core|data|platform|feature/\w+)/src/main/"
# (path pattern, code pattern, message). Matched line by line, comments and strings removed.
CODE_RULES = [
    (r"", r"\bandroidx\.compose\.(material3?|material_icons)\b", "Material component; draw it in :designsystem with Foundation"),
    (r"", r"(?i)\bimport\s+[\w.]*(cupertino|liquidglass)[\w.]*", "iOS look-alike library"),
    (r"^core/", r"^import\s+(android\.|androidx\.(?!compose\.runtime\b))", ":core stays free of Android"),
    (MAIN, r"\b(Instant|LocalDate|LocalTime|LocalDateTime|ZonedDateTime|OffsetDateTime|YearMonth)\.now\(", "read the time from HLClock"),
    (MAIN, r"\bSystem\.currentTimeMillis\(|\bClock\.system\w*\(", "read the time from HLClock"),
    (MAIN, r"\bZoneId\.systemDefault\(|\bTimeZone\.getDefault\(", "take the zone as a parameter or from HLClock"),
    (LOGIC, r"\.roundTo(Int|Long)\(|\bMath\.round\(|\bkotlin\.math\.round\b", "rounds halves differently from Swift; use rounded()"),
    (LOGIC, r"\b(NumberFormat|DecimalFormat|SimpleDateFormat|DateTimeFormatter)\b", "formats without ICU; use LocaleFormats"),
    (MAIN, r"\bGlobalScope\b|\brunBlocking\b", "use Task { } or a suspend function"),
    (MAIN, r"\bprintln\(|\bandroid\.util\.Log\b", "use HLLog"),
    (MAIN + r"(?!.*/HLHaptic\.kt$)", r"\bHapticFeedbackType\.\w|\bHapticFeedbackConstants\b", "name what it says with HLHaptic"),
]
EXCEPTIONS = {
    "core/src/main/kotlin/dev/healthlog/android/util/HLClock.kt",
    "core/src/main/kotlin/dev/healthlog/android/util/LocaleFormats.kt",
}
# Kotlin files that still name the raw type of a haptic. Each has a line in behind.tsv and follows when that is
# settled, Picker.kt after the change it is in now. The list only gets shorter.
RAW_HAPTICS = {
    "ActiveMedicationRow.kt",
    "AddMedicationSheet.kt",
    "EditProfileScreen.kt",
    "InsightsTargetBandEditorSheet.kt",
    "MedicationsLayoutCustomizeSheet.kt",
    "Picker.kt",
    "ScoreTimelinePage.kt",
    "SettingsPageParts.kt",
    "SourcePriorityEditorScreen.kt",
}
# Matched against build files, the version catalogue and resources, in full.
TEXT_RULES = [
    (r"\.(kts|toml)$", r"(?i)cupertino|compose-hig|hig-icons|sf-?symbols", "library with Apple look or symbols"),
    (r"\.(kts|toml)$", r"androidx\.compose\.material", "Material is not a dependency of this app"),
    (r"\.(xml|svg)$", r"(?i)SF ?Symbols?|Template v\.|id=\"Symbols\"|Apple Native CoreSVG|SF-?Pro", "exported SF Symbol"),
]
APPLE_FILES = re.compile(r"(?i)(\.symbolset/|\.xcassets/|\.car$|\.sfsymbols?$|(^|/)SF-?(Pro|Compact|Mono|Rounded|NS)|NewYork.*\.(otf|ttf)$)")


def font_names(data):
    """Family names in a TrueType or OpenType file."""
    offsets = [0]
    if data[:4] == b"ttcf":
        count = struct.unpack(">I", data[8:12])[0]
        offsets = struct.unpack(f">{count}I", data[12 : 12 + 4 * count])
    names = set()
    for offset in offsets:
        tables = struct.unpack(">H", data[offset + 4 : offset + 6])[0]
        for i in range(tables):
            tag, _, start, _ = struct.unpack(">4sIII", data[offset + 12 + 16 * i : offset + 28 + 16 * i])
            if tag != b"name":
                continue
            _, count, strings = struct.unpack(">HHH", data[start : start + 6])
            for j in range(count):
                platform, _, _, kind, length, at = struct.unpack(">6H", data[start + 6 + 12 * j : start + 18 + 12 * j])
                if kind in (1, 16):
                    raw = data[start + strings + at : start + strings + at + length]
                    names.add(raw.decode("utf-16-be" if platform in (0, 3) else "latin-1", "replace"))
    return names


def problems_in(path, data):
    """`path` relative to the repository, `data` its bytes."""
    found = []
    if APPLE_FILES.search(path):
        found.append(f"{path}: Apple asset")
    if re.search(r"(?i)\.(ttf|otf|ttc|woff2?)$", path):
        if re.search(r"(?i)woff2?$", path):
            found.append(f"{path}: ship fonts as ttf or otf, so their name can be read")
        elif unknown := font_names(data) - FONT_FAMILIES or (not font_names(data) and {"without a name"}):
            found.append(f"{path}: font {', '.join(sorted(unknown))} is not on the list of licensed fonts")
        return found
    if not re.search(r"\.(kt|kts|toml|xml|svg)$", path):
        return found
    text = data.decode("utf-8", "replace")
    for where, what, message in TEXT_RULES:
        if re.search(where, path):
            found += [f"{path}:{n}: {message}" for n, line in enumerate(text.split("\n"), 1)
                      if re.search(what, line) and not ALLOWED.search(line)]
    if path.endswith(".kt") and path not in EXCEPTIONS:
        code = "".join(re.sub(r"[^\n]", " ", piece) if string else piece for string, piece in source.pieces(text, kotlin=True))
        for number, (line, raw) in enumerate(zip(code.split("\n"), text.split("\n")), 1):
            if ALLOWED.search(raw):
                continue
            found += [f"{path}:{number}: {message}" for where, what, message in CODE_RULES
                      if re.search(where, path) and re.search(what, line) and not ("HLHaptic" in message and pathlib.PurePath(path).name in RAW_HAPTICS)]
    return found


def main():
    listed = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"], cwd=ROOT, capture_output=True, check=True, text=True
    ).stdout.split("\0")
    files = [p for p in listed if p and (ROOT / p).is_file()]
    problems = [problem for path in files for problem in problems_in(path, (ROOT / path).read_bytes())]
    print("\n".join(problems))
    print(f"{len(problems)} problem(s) in {len(files)} files")
    sys.exit(bool(problems))


if __name__ == "__main__":
    main()
