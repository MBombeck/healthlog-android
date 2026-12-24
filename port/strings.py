#!/usr/bin/env python3
"""Turns the iOS string catalogue into Android resources, all languages.

    strings.py --ios DIR            writes res/values*/strings_ios.xml and LocalizedPlurals.kt
    strings.py --ios DIR --check    what CI runs: resources are current, every key used in Kotlin exists
    strings.py --ios DIR --apple    texts that name an Apple product and have no decision yet

Names follow portmap.string_name. Placeholders become numbered text
placeholders, numbers included: iOS groups the digits of an inserted number the
way the language does, which Java's %d cannot, so LocalizedStrings.kt formats
it first. strings-android.json holds the texts that differ on Android.
"""

import argparse
import json
import pathlib
import re
import sys
from xml.sax.saxutils import escape

import portmap
import source

ROOT = pathlib.Path(__file__).resolve().parent.parent
MODULE = ROOT / "designsystem/src/main"
CATALOGUE = "HealthLog/Resources/Localizable.xcstrings"
PLURALS = MODULE / "kotlin/dev/healthlog/android/designsystem/LocalizedPlurals.kt"
# The forms Android wants to see where iOS leaves one out because it reads like the last one.
QUANTITIES = {language: ("one", "other") for language in ("de", "en", "nl")} | {"es": ("one", "many", "other"), "ru": ("one", "few", "many", "other")}
# "%lld {день|дня|дней}" in a correction: the forms for one, few and many, or for one and other.
CHOICE = re.compile(r"\{([^{}]*\|[^{}]*)\}")
SPECIFIER = re.compile(r"%(?:(\d+)\$)?(?:(lld|ld|d|@)|(\.\d+f)|#@(\w+)@)|%(arg)\b|%%|%")
APPLE = re.compile(
    r"Apple|iPhone|iPad|Siri|Face ?ID|Touch ?ID|App Store|iCloud|Wallet|Shortcuts|Kurzbefehl|\biOS\b|\bWatch\b|TestFlight|Health[ -]App", re.I)


def arguments_of(key):
    """Number of values a key takes."""
    found = [m for m in SPECIFIER.finditer(key) if m[2] or m[3]]
    return max([len(found), *(int(m[1]) for m in found if m[1])], default=0)


def convert(text, count, argument=None, substitution=None):
    """`text` with Android placeholders. A text without values is not a format, its percent signs stay."""
    if not count:
        return text
    position = 0

    def place(match):
        nonlocal position
        if match[5]:
            return f"%{argument}$s"
        if match[4]:
            return substitution(match[4])
        if not (match[2] or match[3]):
            return "%%"
        position += 1
        return f"%{match[1] or position}${match[3] or 's'}"

    return SPECIFIER.sub(place, text)


def quote(text):
    text = escape(text).replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("'", "\\'").replace('"', '\\"')
    if text[:1] in "@?":
        text = "\\" + text
    return f'"{text}"' if text != text.strip(" ") or "  " in text else text


def shown(unit):
    """What a unit of the catalogue says, without the state of its translation."""
    if isinstance(unit, dict) and set(unit) == {"stringUnit"}:
        return shown(unit["stringUnit"])
    if isinstance(unit, dict):
        return unit["value"] if set(unit) <= {"state", "value"} else {name: shown(value) for name, value in unit.items()}
    return unit


def corrected(text):
    """A corrected text as a unit of the catalogue. Its choices follow the number before the last of them."""
    choices = list(CHOICE.finditer(text))
    if not choices:
        return {"stringUnit": {"value": text}}
    values = [m for m in SPECIFIER.finditer(text) if m[2] or m[3]]
    before = max(i for i, m in enumerate(values) if m[2] and m[2] != "@" and m.end() <= choices[-1].start())
    forms = zip(*(m[1].split("|") for m in choices), strict=True)
    names = ("one", "few", "many") if choices[0][1].count("|") == 2 else ("one", "other")
    plural = {}
    for name, form in zip(names, forms, strict=True):
        words = iter(form)
        plural[name] = {"stringUnit": {"value": CHOICE.sub(lambda _: next(words), text)}}
    # Android asks for "other" too; Russian takes it for fractions, which read like "few".
    plural.setdefault("other", plural.get("few"))
    return {"variations": {"plural": plural}, "argument": int(values[before][1] or before + 1)}


def correct(catalogue, corrections):
    """Puts right what a language of iOS says wrong, and stops when iOS says something else by now."""
    for key, languages in corrections.items():
        if key not in catalogue:
            sys.exit(f"strings-android.json: no such key {key!r}")
        for language, correction in languages.items():
            if language == "why":
                continue
            if shown(catalogue[key]["localizations"][language]) != correction["ios"]:
                sys.exit(f"strings-android.json: iOS has another text for {key!r} in {language}; if it is right now, remove the correction")
            catalogue[key]["localizations"][language] = correction.get("unit") or corrected(correction["text"])


def entries(key, unit, count):
    """[(suffix, {quantity: text} or text)] and the arguments that choose a plural form."""
    if "variations" in unit:
        forms = {quantity: form["stringUnit"]["value"] for quantity, form in unit["variations"]["plural"].items()}
        numbers = [i for i, m in enumerate((m for m in SPECIFIER.finditer(key) if m[2] or m[3]), 1) if m[2] != "@"]
        # A dotted key does not name its values; its text does.
        argument = unit.get("argument") or (numbers[0] if numbers else 1)
        total = max(count, *(arguments_of(form) for form in forms.values()), 1)
        return [("", {q: convert(form, total) for q, form in forms.items()})], [argument]
    substitutions = unit.get("substitutions", {})
    text = unit["stringUnit"]["value"]
    if not substitutions:
        return [("", convert(text, max(count, arguments_of(text))))], []
    count = max(count, *(s["argNum"] for s in substitutions.values()))
    forms = {
        name: (s["argNum"], {q: form["stringUnit"]["value"] for q, form in s["variations"]["plural"].items()})
        for name, s in substitutions.items()
    }
    if len(forms) == 1:
        (argument, plural), = forms.values()
        whole = {q: convert(text, count, substitution=lambda _: convert(form, count, argument)) for q, form in plural.items()}
        return [("", whole)], [argument]
    # Two counts in one sentence: each has its own plural, the sentence joins them.
    parts = [(f"_{argument}", {q: convert(form, count, argument) for q, form in plural.items()}) for argument, plural in sorted(forms.values())]
    return [("", convert(text, count, substitution=lambda name: f"%{forms[name][0]}$s")), *parts], sorted(a for a, _ in forms.values())


def build(ios):
    catalogue = json.loads((ios / CATALOGUE).read_text())
    android = json.loads((ROOT / "port/strings-android.json").read_text())
    changed = android["texts"]
    correct(catalogue["strings"], android["corrected"])
    if known := (set(android["added"]) | set(android["leaving"])) & set(catalogue["strings"]):
        sys.exit(f"strings-android.json: iOS has a text for {sorted(known)}")
    # Texts only Android needs, for example where an area is still missing, and texts of an iOS a page has not left yet.
    for key, texts in (android["added"] | android["leaving"]).items():
        # A text that counts brings its whole entry along, as the catalogue of iOS writes it.
        catalogue["strings"][key] = {"localizations": {language: text if isinstance(text, dict) else {"stringUnit": {"value": text}} for language, text in texts.items()}}
    if unknown := set(changed) - set(catalogue["strings"]):
        sys.exit(f"strings-android.json: no such key {sorted(unknown)}")
    moved = [key for key, texts in changed.items() if texts["ios"] != catalogue["strings"][key]["localizations"]["en"]["stringUnit"]["value"]]
    if moved:
        sys.exit(f"strings-android.json: iOS has a new wording for {sorted(moved)}; look at the Android one, then correct \"ios\"")
    languages = sorted({language for entry in catalogue["strings"].values() for language in entry["localizations"]})
    lines, plurals, names = {language: [] for language in languages}, {}, {}
    for key, entry in sorted(catalogue["strings"].items()):
        name = portmap.string_name(key)
        if other := names.setdefault(name, key) != key:
            sys.exit(f"{name} stands for {names[name]!r} and {key!r}")
        built = {}
        for language in languages:
            if language not in entry["localizations"]:
                sys.exit(f"{key!r} has no {language}")
            unit = entry["localizations"][language]
            if key in changed:
                if language not in changed[key]:
                    sys.exit(f"strings-android.json: {key!r} has no {language}")
                unit = {"stringUnit": {"value": changed[key][language]}}
            built[language] = entries(key, unit, arguments_of(key))
        counting = {tuple(by) for _, by in built.values() if by}
        if len(counting) > 1:
            sys.exit(f"{key!r}: the languages count by different values {counting}")
        if counting:
            plurals[name], = counting
        for language, (resources, by) in built.items():
            if counting and not by:
                # Without its own plural the language would fall back to the English one.
                (_, text), = resources
                if len(plurals[name]) == 1:
                    resources = [("", {"other": text})]
                else:
                    resources += [(f"_{argument}", {"other": f"%{argument}$s"}) for argument in plurals[name]]
            for suffix, value in resources:
                if isinstance(value, str):
                    # A text without values is shown as it is; its percent sign is a percent sign.
                    plain = ' formatted="false"' if "%" in value and not re.search(r"%\d+\$s", value) else ""
                    lines[language].append(f'    <string name="{name}{suffix}"{plain}>{quote(value)}</string>')
                else:
                    value = {q: value["other"] for q in QUANTITIES.get(language, ()) if q not in value} | value
                    items = "".join(f'<item quantity="{q}">{quote(t)}</item>' for q, t in value.items())
                    lines[language].append(f'    <plurals name="{name}{suffix}">{items}</plurals>')
    # Two states of a dose with one word say the opposite of what happened.
    for language in languages:
        words = {key: shown(entry["localizations"][language]) for key, entry in catalogue["strings"].items() if key in ("med.dose.state.missed", "med.dose.state.skipped", "med.dose.state.taken")}
        if len({json.dumps(word, ensure_ascii=False).lower() for word in words.values()}) < len(words):
            sys.exit(f"{language}: one word for two states of a dose, {words}")
    result = {}
    for language in languages:
        # A language with a script needs the longer form: "zh-Hans" is values-b+zh+Hans.
        qualifier = "b+" + language.replace("-", "+") if "-" in language else language
        folder = "values" if language == catalogue["sourceLanguage"] else f"values-{qualifier}"
        head = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by port/strings.py from Localizable.xcstrings. Do not edit. -->\n'
        result[MODULE / "res" / folder / "strings_ios.xml"] = head + "<resources>\n" + "\n".join(lines[language]) + "\n</resources>\n"
    table = "\n".join(f'    "{name}" to intArrayOf({", ".join(map(str, by))}),' for name, by in plurals.items())
    result[PLURALS] = (
        "// Written by port/strings.py from Localizable.xcstrings. Do not edit.\npackage dev.healthlog.android.designsystem\n\n"
        "/** Which value of a text chooses its plural form, counted from one. */\n"
        f"internal val localizedPlurals: Map<String, IntArray> = mapOf(\n{table}\n)\n")
    return result, catalogue["strings"]


CALL = re.compile(r'\b(?:localized|localizedString)\($')


def unknown_keys(keys):
    """Keys used in Kotlin that the catalogue does not have. iOS would show the key itself."""
    for path in sorted(ROOT.glob("**/src/main/**/*.kt")):
        before = ""
        for string, text in source.pieces(path.read_text(), kotlin=True):
            if string and CALL.search(before.rstrip()) and "$" not in text.replace("\\$", ""):
                key = json.loads(text.replace("\\$", "$")) if text[:3] != '"""' else text[3:-3]
                if key not in keys:
                    yield f"{path.relative_to(ROOT)}: no text {key!r}"
            before = text


def unread(keys):
    """Texts iOS has dropped that no page here reads any more."""
    code = "\n".join(path.read_text() for path in sorted(ROOT.glob("**/src/main/**/*.kt")))
    for key in keys:
        if json.dumps(key, ensure_ascii=False) not in code and not re.search(rf"\.{portmap.string_name(key)}\b", code):
            yield f"strings-android.json: nothing reads {key!r} any more; take it out of \"leaving\""


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--apple", action="store_true")
    options = parser.parse_args()
    files, strings = build(options.ios)
    if options.apple:
        decided = json.loads((ROOT / "port/strings-android.json").read_text())
        for key, entry in sorted(strings.items()):
            text = json.dumps(entry["localizations"]["en"], ensure_ascii=False)
            if APPLE.search(text) and key not in decided["texts"] and key not in decided["kept"]:
                print(key, "|", " / ".join(re.findall(r'"value": "((?:[^"\\]|\\.)*)"', text)))
        return
    problems = [*unknown_keys(strings), *unread(json.loads((ROOT / "port/strings-android.json").read_text())["leaving"])]
    for path, text in files.items():
        if path.is_file() and path.read_text() == text:
            continue
        if options.check:
            problems.append(f"{path.relative_to(ROOT)} is out of date")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
    print("\n".join(problems))
    print(f"{len(strings)} texts, {len(files) - 1} languages, {len(problems)} problem(s)")
    sys.exit(bool(problems))


if __name__ == "__main__":
    main()
