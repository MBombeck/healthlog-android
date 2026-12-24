#!/usr/bin/env python3
"""The whole app in one table: which screen of the iPhone is where on Android, there or missing.

    appmap.py --ios DIR                            prints it as Markdown, for the summary of a CI run
    appmap.py --ios DIR --german FILE [--newer DIR]    writes it in German, with the screens a later iOS release adds

The screens are the views of the iOS source that fill a page or a sheet, their
state comes from port/map.tsv and port/scope.txt, what still leads nowhere from
the "omitted" lines of the Kotlin files, the proof from port/accepted and
port/reference. A screen is called what stands above it in the text catalogue,
or what port/screen-names.tsv calls it where nothing does.
"""

import argparse
import collections
import datetime
import json
import pathlib
import re
import subprocess

import portmap
import probes
import reference
import shown
import source

SCREEN = re.compile(r"(?P<head>[^\n]*)\bstruct (?P<name>\w+?(?:Screen|Sheet|Page|Step|Form|Cover|Flow|Editor|Gate))(?:<[^{]*?>)?\s*:[^{]*?\bView\b")
TITLE = re.compile(r'(?:navigationTitle|HLSheetScaffold|hlPageTitle|HLTabHeader|HLPageHeading)\(\s*(?:title: )?(?:Text\()?(?:String\(localized: )?"([^"\\]+)"')
# Folder below HealthLog/Screens: (German, English). In the order of the app.
AREAS = {
    "Dashboard": ("Startseite", "Home"), "Timeline": ("Zeitleiste", "Timeline"), "Medications": ("Medikamente", "Medications"), "GLP1": ("GLP-1", "GLP-1"),
    "Capture": ("Erfassen", "Log"), "Measurements": ("Messwerte", "Measurements"), "Measure": ("Messwert erfassen", "Add a measurement"),
    "CustomMetrics": ("Eigene Messgrößen", "Custom metrics"), "Charts": ("Diagramme", "Charts"), "Insights": ("Insights", "Insights"), "Coach": ("Coach", "Coach"),
    "Mood": ("Stimmung", "Mood"), "MentalHealth": ("Seelisches Wohlbefinden", "Mental wellbeing"), "Cycle": ("Zyklus", "Cycle"),
    "Labs": ("Laborwerte", "Labs"), "Documents": ("Dokumente", "Documents"), "Imaging": ("Bildgebung", "Imaging"), "Visits": ("Termine", "Visits"),
    "Vaccinations": ("Impfungen", "Vaccinations"), "Illness": ("Krankheiten", "Illness"), "Seizures": ("Anfälle", "Seizures"), "Records": ("Allergien und Familie", "Allergies and family"),
    "AboutMe": ("Über mich", "About me"), "LifeCircumstances": ("Lebensumstände", "Life circumstances"), "Environment": ("Umwelt", "Environment"),
    "Nutrition": ("Ernährung", "Nutrition"), "Workouts": ("Training", "Workouts"), "PersonalRecords": ("Rekorde", "Personal records"), "Achievements": ("Erfolge", "Achievements"),
    "Sharing": ("Teilen", "Sharing"), "DoctorReport": ("Arztbericht", "Doctor report"), "Notifications": ("Mitteilungen und Vorsorge", "Notifications and check-ups"),
    "Onboarding": ("Einstieg und Anmeldung", "Setup and sign-in"), "PersonalSettings": ("Profil", "Profile"), "Settings": ("Mehr und Einstellungen", "More and settings"), "Shared": ("Gemeinsames", "Shared"),
}
HERE = ("ported", "adapter")
# A reason that speaks of something still to come, and not of a difference that stays.
TO_COME = re.compile(r"(?i)\b(comes? with|come with|package|until|not here yet|not there yet|with its (?:page|sheet)|in the browser|once )")


def words(name):
    return re.sub(r"(?<=[a-z])(?=[A-Z])", " ", re.sub(r"(Screen|Sheet|Page|Step|Form|Cover|Flow|Editor|Gate)$", "", name))


class Texts:
    def __init__(self, ios):
        self.keys = json.loads((ios / "HealthLog/Resources/Localizable.xcstrings").read_text(encoding="utf-8"))["strings"]

    def __call__(self, key, language):
        unit = self.keys.get(key, {}).get("localizations", {}).get(language, {}).get("stringUnit")
        return unit["value"] if unit else key if language == "en" and " " in key or key[:1].isupper() else None


def given_names(port=portmap.PORT):
    path = port / "screen-names.tsv"
    lines = [line.split("\t") for line in path.read_text(encoding="utf-8").splitlines()[1:]] if path.is_file() else []
    return {view: {"de": german, "en": english} for view, german, english in lines}


def screens(ios):
    """[(area, view, path, {language: title})]"""
    texts, given, found = Texts(ios), given_names(), []
    for path in sorted((ios / "HealthLog/Screens").rglob("*.swift")):
        code = source.without_blocks(source.strip(path.read_text(encoding="utf-8")), r"#Preview\b[^{]*")
        for match in SCREEN.finditer(code):
            if "private" in match["head"]:
                continue
            following = SCREEN.search(code, match.end())
            title = TITLE.search(code, match.end(), following.start() if following else len(code))
            names = {language: title and texts(title[1], language) for language in ("de", "en")}
            found.append((path.relative_to(ios / "HealthLog/Screens").parts[0], match["name"], str(path.relative_to(ios)),
                          given.get(match["name"]) or {language: name if name and "%" not in name else words(match["name"]) for language, name in names.items()}))
    return found


def gaps(kotlin):
    """The names an "omitted" line leaves for later."""
    return [name.strip() for match in re.finditer(r"//\s*omitted:\s*([^:]+):\s*(.+)", kotlin) if TO_COME.search(match[2]) for name in match[1].split(",")]


def survey(ios, port=portmap.PORT):
    """Everything the page shows."""
    rows, (_, later, _) = portmap.read_rows(port), portmap.read_scope(ios, port)
    evidence, trees, all_screens = shown.shown(ios, port), reference.trees(port / "reference"), screens(ios)
    titles = {name: title for _, name, _, title in all_screens}
    table = collections.OrderedDict((area, []) for area in AREAS)
    for area, name, path, title in all_screens:
        row = rows.get(path)
        entry = {"name": name, "title": title, "state": "missing", "where": "", "gaps": [], "captures": 0, "compared": 0, "why": later.get(path, "")}
        if row and row["status"] in HERE:
            files = {kotlin: (port.parent / kotlin).read_text(encoding="utf-8") for kotlin in row["kotlin"].split(",")}
            code, declares = "\n".join(files.values()), re.compile(rf"\bfun (?:\w+\.)?{name}\b")
            captures = set().union(*evidence.get(path, {}).values(), set(filter(None, row["captures"].split(","))))
            left = gaps(code)
            # A file can be here without this one of its screens.
            here = declares.search(code) or re.search(rf"\b(?:class|object) {name}\b", code)
            entry.update(
                state=("gaps" if left else "here") if here else "missing", where=next((kotlin for kotlin, text in files.items() if declares.search(text)), next(iter(files))), captures=len(captures),
                gaps=[titles[gap] for gap in left if gap in titles and gap != name], compared=len(captures & trees.keys()), left=len(left))
        elif row and row["status"] == "dropped":
            entry.update(state="dropped", why=row["note"])
        elif row:
            entry.update(why=row["note"] or row["package"])
        table.setdefault(area, []).append(entry)
    lines = collections.defaultdict(collections.Counter)
    for path in sorted((ios / "HealthLog").rglob("*.swift")):
        name = str(path.relative_to(ios))
        area = path.relative_to(ios / "HealthLog").parts
        state = rows[name]["status"] if name in rows else "never" if later.get(name) == "never" else "later"
        count = source.code_lines(path.read_text(encoding="utf-8"))
        lines[area[1] if area[0] == "Screens" and len(area) > 2 else "*"][state] += count
        lines["all"][state] += count
    return table, lines


WORDS = {
    "de": {
        "here": "da", "gaps": "da, mit Lücken", "missing": "fehlt", "dropped": "entfällt", "area": "Bereich", "screen": "Bildschirm", "state": "Stand", "open": "Was darin noch fehlt",
        "proof": "Aufnahmen", "sum": "Übersicht", "more": "und {} weitere Stellen", "some": "{} Stellen", "all": "Alle Bildschirme", "code": "Code übertragen", "count": "Bildschirme da",
        "none": "noch keine", "where": "Auf Android",
    },
    "en": {
        "here": "there", "gaps": "there, with gaps", "missing": "missing", "dropped": "not on Android", "area": "Area", "screen": "Screen", "state": "State", "open": "Still missing in it",
        "proof": "Captures", "sum": "Overview", "more": "and {} more places", "some": "{} places", "all": "All screens", "code": "Code transferred", "count": "Screens there",
        "none": "none yet", "where": "On Android",
    },
}


def share(count):
    whole = sum(number for state, number in count.items() if state not in ("dropped", "never"))
    return round(100 * sum(count[state] for state in HERE) / whole) if whole else 0


def overview(table, lines, language):
    say, column = WORDS[language], 0 if language == "de" else 1
    yield f"| {say['area']} | {say['count']} | {say['code']} |"
    yield "|---|---:|---:|"
    for area, entries in table.items():
        wanted = [entry for entry in entries if entry["state"] != "dropped"]
        if wanted:
            yield f"| {AREAS.get(area, (area, area))[column]} | {sum(e['state'] in ('here', 'gaps') for e in wanted)} / {len(wanted)} | {share(lines[area])} % |"


def details(table, language):
    say, column = WORDS[language], 0 if language == "de" else 1
    yield f"| {say['area']} | {say['screen']} | iOS | {say['state']} | {say['where']} | {say['open']} | {say['proof']} |"
    yield "|---|---|---|---|---|---|---:|"
    for area, entries in table.items():
        for entry in entries:
            names = list(dict.fromkeys(gap[language] for gap in entry["gaps"]))
            rest = entry.get("left", 0) - len(entry["gaps"])
            left = " ".join([*filter(None, [", ".join(names)]), *([say["more" if names else "some"].format(rest)] if rest > 0 else [])]) if entry["state"] == "gaps" else ""
            proof = str(entry["captures"] or say["none"]) if entry["state"] in ("here", "gaps") else ""
            module, _, file = entry["where"].partition("/src/main/")
            where = f"`{module}`, {pathlib.PurePath(file).name}" if entry["state"] in ("here", "gaps") else ""
            cells = (AREAS.get(area, (area, area))[column], entry["title"][language], f"`{entry['name']}`", say[entry["state"]], where, left, proof)
            yield "| " + " | ".join(cell.replace("|", "/") for cell in cells) + " |"


def totals(table):
    states = collections.Counter(entry["state"] for entries in table.values() for entry in entries)
    return states, states["here"] + states["gaps"], sum(states.values()) - states["dropped"]


def english(ios):
    table, lines = survey(ios)
    states, there, wanted = totals(table)
    release = portmap.read_reference()["version"]
    return "\n".join([
        f"## {there} of {wanted} screens of iOS {release} are here, {states['gaps']} of them with gaps; {share(lines['all'])} % of the code", "",
        *overview(table, lines, "en"), "", "<details><summary>All screens</summary>", "", *details(table, "en"), "", "</details>", ""])


def newer(ios, later):
    """The screens a later release has and the reference has not."""
    known = {name for _, name, _, _ in screens(ios)}
    return [(area, name, title) for area, name, _, title in screens(later) if name not in known]


def german(ios, later=None):
    table, lines = survey(ios)
    states, there, wanted = totals(table)
    release = portmap.read_reference()["version"]
    known = collections.Counter(row["kind"] for row in probes.read_exceptions())
    compared = len(reference.trees())
    head = subprocess.run(["git", "-C", str(portmap.PORT.parent), "log", "-1", "--format=%h, %cd", "--date=format:%d.%m.%Y %H:%M"], capture_output=True, text=True).stdout.strip()
    out = [
        "# HealthLog für Android: was da ist und was fehlt", "",
        f"Erzeugt am {datetime.date.today():%d.%m.%Y} aus der Karte des Android-Repos (Stand {head}). Bezug ist iOS {release}. Nicht von Hand ändern, sondern neu erzeugen:", "",
        "```", "python3 port/appmap.py --ios <iOS-Quelltext> --german <diese Datei>", "```", "",
        "## Kurz", "",
        f"- **{there} von {wanted} Bildschirmen** sind auf Android da, davon {states['gaps']} mit Lücken. {states['missing']} fehlen noch.",
        f"- **{share(lines['all'])} % des Codes** sind übertragen, mitgezählt sind auch die Teile unter den Bildschirmen (Daten, Rechnen, Gestaltung).",
        f"- Mit dem iPhone verglichen: {compared} Aufnahmen." + ("" if compared else " Die Bilder mit Bedienbaum kommen mit dem nächsten iOS-Build, der Vergleich ist vorbereitet."),
        f"- {known['unshown']} Zustände der vorhandenen Bildschirme hat noch keine Aufnahme gezeigt, {known['unasked']} übertragene Anfragen sind noch nicht mit dem iPhone verglichen.", "",
        "„Da, mit Lücken“ heißt: Der Bildschirm steht und wird benutzt, einzelne Wege darin kommen erst mit einem späteren Paket. Was fehlt, öffnet bis dahin die Web-App oder wird nicht angeboten. Dass kein Knopf ins Leere führt, prüft ein eigener Wächter: Er tippt jeden an.", "",
        "## Übersicht", "", *overview(table, lines, "de"), "",
        "Der Anteil am Code zählt je Bereich nur die Dateien seiner Bildschirme.", "",
        "## Alle Bildschirme", "", *details(table, "de"), "",
    ]
    if later:
        fresh = newer(ios, later)
        out += [f"## Neu seit iOS {release}", "", f"{len(fresh)} Bildschirme hat iOS erst nach {release} bekommen. Sie kommen mit dem Nachzug.", ""]
        out += [f"- {AREAS.get(area, (area, area))[0]}: {title['de']} (`{name}`)" for area, name, title in fresh] + [""]
    return "\n".join(out)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ios", type=pathlib.Path, required=True)
    parser.add_argument("--german", type=pathlib.Path)
    parser.add_argument("--newer", type=pathlib.Path)
    options = parser.parse_args()
    if options.german:
        options.german.write_text(german(options.ios, options.newer), encoding="utf-8")
    else:
        print(english(options.ios))


if __name__ == "__main__":
    main()
