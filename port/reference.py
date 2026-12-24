#!/usr/bin/env python3
"""Takes in what the iPhone app wrote down about its own screens.

    reference.py import BUNDLE [--ios 1.8.0] [--variant FOLDER=VARIANT]
                                the trees of a capture run, as port/reference/trees/<capture>.tsv, and for every
                                capture one of our tests names the answers the iPhone got, as
                                testing/hermetic/captures/<capture>/<variant>.json.gz
    reference.py list           which captures there are, and which of them Android has too

port/reference/README.md describes a bundle. Only the trees and the made-up
answers of the UI test world come into the repository. The pictures hold Apple's
font and symbols, they stay where they are; `treediff.py sheet` lays them beside
ours on the machine of whoever looks.
"""

import argparse
import collections
import csv
import datetime
import gzip
import json
import pathlib
import re
import struct
import sys

import tree

ROOT = pathlib.Path(__file__).resolve().parent.parent
HERE = pathlib.Path(__file__).resolve().parent / "reference"
COLUMNS = {"pairs": ["android", "ios", "from", "to", "note"], "accepted": ["capture", "variant", "kind", "what", "reason"], "open": ["capture", "variant", "kind", "what"]}
LANGUAGES = {"english": "en", "german": "de", "deutsch": "de", "korean": "ko", "en": "en", "de": "de", "ko": "ko"}
LARGEST = re.compile(r"(?i)largest|ax\d|xxl|accessibility|grö(ß|ss)te")
# (language, appearance, largest text) of the iPhone: the variant of Android.
VARIANTS = {("en", "dark", False): "englishDark", ("de", "light", False): "germanLight", ("ko", "light", False): "koreanLight", ("de", "light", True): "germanLargestFont"}
# The sweep of the iOS app writes this beside each picture, see HealthLogUITests/Support/ScreenRecord.swift there.
RECORDED = ".http.jsonl"
# The clock of the Mac the sweep runs on, where nothing else is said.
ZONE = "Europe/Berlin"
OUR_WIDTH, LARGEST_PHONE = 402, 500
# The text size of iOS that Android's largest one, 200 %, can be laid beside.
COMPARABLE = re.compile(r"(?i)^(accessibility1|ax1|accessibility-?medium|UICTContentSizeCategoryAccessibilityM)$")


def variant_of(name):
    """The variant a folder or a file name speaks of: "de-light", "english-dark", "iphone-ko", "de-ax1"."""
    parts = re.findall(r"[a-zäöüß]+\d*", name.lower())
    language = next((LANGUAGES[part] for part in parts if part in LANGUAGES), None)
    look = "dark" if "dark" in parts else "light"
    return VARIANTS.get((language, look, bool(LARGEST.search(name))))


def picture_size(path):
    """Width and height of a PNG in pixels."""
    with path.open("rb") as file:
        head = file.read(24)
    return struct.unpack(">II", head[16:24]) if head[:8] == b"\x89PNG\r\n\x1a\n" else None


DESCRIBED = re.compile(
    r"^(?P<indent>[ \t→]*)(?P<role>[A-Z]\w+)[^{]*?, (?:0x[0-9a-f]+, )?(?:traits: \d+, )?\{\{(?P<x>[-\d.e+inf]+), (?P<y>[-\d.e+inf]+)\}, \{(?P<w>[-\d.e+inf]+), (?P<h>[-\d.e+inf]+)\}\}(?P<rest>.*)$")


def table(name, folder=HERE):
    path = folder / f"{name}.tsv"
    if not path.is_file():
        return []
    lines = [line for line in path.read_text(encoding="utf-8").splitlines() if line and line[0] != "#"]
    rows = list(csv.DictReader(lines, delimiter="\t", quoting=csv.QUOTE_NONE))
    if lines and lines[0].split("\t") != COLUMNS[name]:
        sys.exit(f"{path.name}: the columns are {', '.join(COLUMNS[name])}")
    if broken := [str(n) for n, line in enumerate(lines, 1) if len(line.split("\t")) != len(COLUMNS[name])]:
        sys.exit(f"{path.name}: line {', '.join(broken)} has not {len(COLUMNS[name])} columns")
    return rows


def described(text):
    """`XCUIApplication.debugDescription`, for a run that wrote nothing better."""
    root = {"role": "application", "children": []}
    stack = [(-1, root)]
    for line in text.splitlines():
        if not (match := DESCRIBED.match(line)):
            continue
        depth, rest = len(match["indent"].replace("→", " ")), match["rest"]
        node = {"role": match["role"], "frame": [match[k] for k in "xywh"], "enabled": ", Disabled" not in rest, "selected": ", Selected" in rest, "children": []}
        for key in ("identifier", "label", "value"):
            if found := re.search(rf", {key}: (?:'(.*?)'(?=, \w+:|, [A-Z]|$)|([^,]*))", rest):
                node[key] = found[1] if found[1] is not None else found[2]
        while stack[-1][0] >= depth:
            stack.pop()
        stack[-1][1]["children"].append(node)
        stack.append((depth, node))
    return root


def bundle_facts(folder):
    for name in ("bundle.json", "moment.json"):
        if (folder / name).is_file():
            return tree.load(folder / name)
    return {}


def picture_of(path):
    name = path.name.split(".")[0]
    for place in (path.with_name(f"{name}.png"), path.parent.parent / "shots" / path.parent.name / f"{name}.png", path.parent.parent / "shots" / f"{name}.png"):
        if place.is_file():
            return place
    return None


def seconds(text):
    return datetime.datetime.fromisoformat(text).timestamp()


def exchanges(folder):
    """{picture: ([every request since the app was started, with its answer], moment of the picture)} of one folder.

    `<picture>.http.jsonl` only holds what was asked since the picture before. A picture without one belongs to the
    start of the app that asked last, which the time of its file tells; copied without that, it stays without requests.
    """
    own = {path.name.removesuffix(RECORDED): [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line]
           for path in folder.glob(f"*{RECORDED}")}
    every = sorted((entry for entries in own.values() for entry in entries), key=lambda entry: seconds(entry["at"]))
    found = {}
    for path in folder.glob("*.tree.json"):
        name, taken = path.name.removesuffix(".tree.json"), path.stat().st_mtime
        last = max(own.get(name) or [e for e in every if seconds(e["at"]) <= taken] or [None], key=lambda e: seconds(e["at"]) if e else 0)
        is_near = last is not None and 0 <= taken - seconds(last["at"]) < 600
        if last is None or not is_near and name not in own:
            continue
        moment = datetime.datetime.fromtimestamp(int(taken if is_near else seconds(last["at"])), datetime.timezone.utc)
        so_far = [e for e in every if e.get("launch") == last.get("launch") and seconds(e["at"]) <= seconds(last["at"])]
        found[name] = (so_far, moment.strftime("%Y-%m-%dT%H:%M:%SZ"))
    return found


def language_heard(found):
    """What the app in a folder asked for: every request of it names the language of the app."""
    heard = collections.Counter(entry.get("requestHeaders", {}).get("Accept-Language", "")[:2] for entries, _ in found.values() for entry in entries)
    heard.pop("", None)
    return heard.most_common(1)[0][0] if heard else ""


def read(folder, named=None):
    """{capture: [Screen]}, {(capture, variant): the exchange behind it}, and what could not be used."""
    named, facts, found, behind, unused = named or {}, bundle_facts(folder), {}, {}, []
    recorded = {place: exchanges(place) for place in {path.parent for path in folder.rglob("*.tree.json")}}
    for path in sorted([*folder.rglob("*.json"), *folder.rglob("*.txt")]):
        if path.name in ("bundle.json", "moment.json") or path.name.startswith("_"):
            continue
        raw = described(path.read_text(encoding="utf-8")) if path.suffix == ".txt" else tree.load(path)
        own = raw if isinstance(raw, dict) else {}
        place, stem = str(path.parent.relative_to(folder)), path.stem.removesuffix(".tree")
        exchange, taken = recorded.get(path.parent, {}).get(stem, ([], ""))
        # What the file says of itself counts more than the name of its folder.
        said = own.get("variant") or " ".join(str(own.get(key, "")) for key in ("language", "appearance", "textSize"))
        heard = f"{language_heard(recorded.get(path.parent, {}))} {place}"
        variant = named.get(place) or (said if said in tree.VARIANTS else None) or variant_of(said) or variant_of(place) or variant_of(stem) or variant_of(heard)
        if not variant:
            unused.append(f"{path.relative_to(folder)}: no variant of ours, name it with --variant '{place}=germanLight'")
            continue
        picture = picture_of(path)
        size = [own.get("width") or facts.get("width"), own.get("height") or facts.get("height")]
        if not all(size) and (own.get("type") or own.get("role")) == "application":
            size = tree.element(own).frame[2:]
        if not all(size) and picture:
            scale = own.get("scale") or facts.get("scale") or 3
            size = [side / scale for side in picture_size(picture)]
        if not all(size):
            unused.append(f"{path.relative_to(folder)}: neither a width nor a picture says how large the screen was")
            continue
        if min(size) > LARGEST_PHONE:
            unused.append(f"{path.relative_to(folder)}: {min(size):g} points wide, that is no phone")
            continue
        moment = own.get("moment") or own.get("time") or facts.get("moment") or taken or datetime.datetime.fromtimestamp(
            (picture or path).stat().st_mtime, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        largest = re.search(r"ax\d", place)
        text_size = str(own.get("textSize") or facts.get("textSizes", {}).get(variant) or (largest[0] if largest else ""))
        name = own.get("name") or re.sub(r"[-_.](english|german|korean|en|de|ko)?[-_.]?(dark|light|largest|ax\d)$", "", stem, flags=re.I)
        screen = tree.from_iphone(own if "elements" in own or "children" in own else raw, name, variant, size, moment, text_size, tree.requests(exchange))
        if not screen.elements:
            unused.append(f"{path.relative_to(folder)}: holds no element")
            continue
        known = found.setdefault(name, {}).get(variant)
        if known and abs(known.width - OUR_WIDTH) <= abs(screen.width - OUR_WIDTH):
            unused.append(f"{path.relative_to(folder)}: there is one of a phone {known.width:g} points wide already")
            continue
        found[name][variant] = screen
        behind[name, variant] = exchange
    return {name: list(variants.values()) for name, variants in found.items()}, behind, unused


def world(entries, moment, zone):
    """The answers of one start of the app, for `HermeticWorld`. Asked twice, the later answer is the one the picture shows."""
    answers = {}
    for entry in entries:
        question = entry["path"] + (f"?{entry['query']}" if entry.get("query") else "")
        row = {"status": entry["status"], "body": entry["response"]}
        if not entry.get("contentType", "application/json").startswith("application/json"):
            row["type"] = entry["contentType"]
        answers[question if entry["method"] == "GET" else f"{entry['method']} {question}"] = row
    return {"moment": moment, "zone": zone, "answers": answers, "lists": []}


def names_of_our_tests(root=ROOT):
    """Every text in a test that could be the name of a capture."""
    return {name for path in root.glob("**/src/test/**/*.kt") for name in re.findall(r'"([\w.-]+)"', path.read_text(encoding="utf-8"))}


def take(folder, named=None, version="", target=HERE, root=ROOT):
    found, behind, unused = read(folder, named)
    (target / "trees").mkdir(parents=True, exist_ok=True)
    facts, ours = bundle_facts(folder), names_of_our_tests(root)
    theirs = {pair["ios"] for pair in table("pairs", target) if pair["android"] in ours} | ours
    for name, screens in found.items():
        path = target / "trees" / f"{name}.tsv"
        # A run may hold one language only; the others stay.
        known = tree.parsed(path.read_text(encoding="utf-8"), name) if path.is_file() else {}
        known.update({screen.variant: screen for screen in screens})
        path.write_text(tree.written(known.values()), encoding="utf-8")
        for screen in screens:
            if name in theirs and behind[name, screen.variant]:
                answers = root / "testing/hermetic/captures" / name / f"{screen.variant}.json.gz"
                answers.parent.mkdir(parents=True, exist_ok=True)
                text = json.dumps(world(behind[name, screen.variant], screen.moment, facts.get("zone", ZONE)), ensure_ascii=False, sort_keys=True)
                answers.write_bytes(gzip.compress(text.encode(), mtime=0))
    if found:
        version = version or facts.get("ios", "")
        (target / "release").write_text(f"{version or 'unknown'}\n", encoding="utf-8")
    return found, unused


def trees(target=HERE):
    """{capture: {variant: Screen}} of everything taken in so far."""
    return {path.stem: tree.parsed(path.read_text(encoding="utf-8"), path.stem) for path in sorted((target / "trees").glob("*.tsv"))}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["import", "list"])
    parser.add_argument("bundle", type=pathlib.Path, nargs="?")
    parser.add_argument("--ios", default="")
    parser.add_argument("--variant", action="append", default=[], metavar="FOLDER=VARIANT")
    options = parser.parse_args()
    if options.command == "import":
        if not options.bundle or not options.bundle.is_dir():
            sys.exit("import needs the folder of a capture run")
        named = dict(pair.split("=", 1) for pair in options.variant)
        if wrong := set(named.values()) - set(tree.VARIANTS):
            sys.exit(f"unknown variant {', '.join(wrong)}; there are {', '.join(tree.VARIANTS)}")
        found, unused = take(options.bundle, named, options.ios)
        print("\n".join(unused))
        print(f"{len(found)} captures, {sum(map(len, found.values()))} trees taken in, {len(unused)} files left out")
        sys.exit(not found)
    import treediff
    pairs = treediff.read_pairs()
    for name, screens in trees().items():
        ours = [pair.android for pair in pairs if pair.ios == name] or ([name] if (treediff.ACCEPTED / f"{name}.tsv").is_file() else [])
        print(f"{name}\t{', '.join(sorted(screens))}\t{', '.join(ours) or 'not on Android'}")


if __name__ == "__main__":
    main()
