#!/usr/bin/env python3
"""Compares our screens with those of the iPhone, element by element.

    treediff.py check [DIR]             what CI runs after the tests: fails on every difference nobody has explained
    treediff.py open [DIR]              writes the differences of now into port/reference/open.tsv, the list of what is left to do
    treediff.py sheet DIR BUNDLE OUT [FOLDER=VARIANT]
                                        a page with the picture pairs, the ones that differ most first. BUNDLE may also
                                        hold pictures without trees; a folder that does not say its language is named

DIR holds the captures of a test run (`build/outputs/captures`), or an unpacked
artifact of CI. The other side are port/reference/trees. A capture is compared
with the one of the same name, or with the one port/reference/pairs.tsv names.

What counts: which elements there are and in which order, their words, their
role, whether they can be used, where they stand (2 points, and a shift counts
once, where it begins), how many lines a text has, and what the app has asked
the server until then. A difference is either
wrong, or has a line with its reason in port/reference/accepted.tsv. open.tsv
holds what is known and not yet settled; it may only get shorter.
"""

import bisect
import collections
import dataclasses
import fnmatch
import html
import json
import os
import pathlib
import sys

import reference
import tree

PORT = pathlib.Path(__file__).resolve().parent
ACCEPTED = PORT / "accepted"
TOLERANCE = 2.0
FAR = 8.0
COLUMNS, table = reference.COLUMNS, reference.table


@dataclasses.dataclass(frozen=True)
class Pair:
    android: str
    ios: str
    begin: str = ""
    end: str = ""


@dataclasses.dataclass(frozen=True)
class Difference:
    kind: str
    what: str
    ios: str = ""
    android: str = ""

    def __str__(self):
        return f"{self.kind:8} {self.what[:90]}" + (f"  iPhone {self.ios[:90]!r}, here {self.android[:90]!r}" if self.ios or self.android else "")


def read_pairs(folder=reference.HERE):
    return [Pair(row["android"], row["ios"], row["from"], row["to"]) for row in table("pairs", folder)]


def part(elements, begin, end):
    """The elements from the one called `begin` up to the one called `end`: our gallery shows in pages what the iPhone has on one."""
    names = [{e.id, e.label} for e in elements]
    first = next((n for n, name in enumerate(names) if begin and begin in name), 0)
    last = next((n for n, name in enumerate(names) if n > first and end and end in name), len(elements))
    return elements[first:last]


def match(theirs, ours):
    """[(index there, index here)]: by identifier and words, by identifier, by words and role, by words, and what has neither by its role."""
    pairs, left_there, left_here = {}, list(range(len(theirs))), list(range(len(ours)))
    ways = (
        lambda e: (e.id, e.label) if e.id else None,
        lambda e: e.id or None,
        lambda e: (e.label, next((n for n, group in enumerate(tree.SAME_ROLE) if e.role in group), e.role)) if e.label else None,
        lambda e: e.label or None,
        lambda e: None if e.id or e.label else e.role,
    )
    for key in ways:
        waiting = collections.defaultdict(collections.deque)
        for index in left_here:
            if (name := key(ours[index])) is not None:
                waiting[name].append(index)
        for index in list(left_there):
            if (name := key(theirs[index])) is not None and waiting[name]:
                pairs[index] = waiting[name].popleft()
                left_there.remove(index)
                left_here.remove(pairs[index])
    return sorted(pairs.items()), left_there, left_here


def words_within(elements, texts):
    """{index of an element: [index of a text that is a part of it]}: the smallest one that holds and says it."""
    found = collections.defaultdict(list)
    for index, text in enumerate(texts):
        holders = [n for n, e in enumerate(elements) if text.label in e.said and tree.is_within(text.frame, e.frame)]
        if holders:
            found[min(holders, key=lambda n: elements[n].frame[2] * elements[n].frame[3])].append(index)
    return found


def out_of_order(pairs):
    """The pairs that break the order of the rest: everything outside of the longest rising run."""
    tails, back, last = [], {}, []
    for index, (_, here) in enumerate(pairs):
        at = bisect.bisect_left(tails, here)
        back[index] = last[at - 1] if at else None
        if at == len(tails):
            tails.append(here)
            last.append(index)
        else:
            tails[at], last[at] = here, index
    kept, index = set(), last[-1] if last else None
    while index is not None:
        kept.add(index)
        index = back[index]
    return [pair for index, pair in enumerate(pairs) if index not in kept]


def frame_differences(pairs, theirs, ours, moved=()):
    """Width, height and place. A block that is too high moves all below it: only the first of them is named.

    Ours with a number of lines is nothing but a text. `moved` holds (place there, shift) of the blocks, so the words on a block that moved do not count once more.
    """
    shift, moved = 0.0, sorted(moved)
    for there, here in pairs:
        a, b = theirs[there], ours[here]
        if a.frame[2:] == (0, 0) or b.frame[2:] == (0, 0):
            continue
        name, delta = a.name, [mine - other for mine, other in zip(b.frame, a.frame)]
        if abs(delta[0]) > TOLERANCE:
            yield Difference("x", name, f"{a.frame[0]:g}", f"{b.frame[0]:g}")
        above = bisect.bisect_right(moved, (a.frame[1], float("inf"))) - 1
        if above >= 0 and abs(delta[1] - moved[above][1]) <= TOLERANCE:
            shift = delta[1]
        elif abs(delta[1] - shift) > TOLERANCE:
            yield Difference("y", name, f"{a.frame[1]:g}", f"{b.frame[1]:g}")
            shift = delta[1]
        # Another font is another width; what a text has to keep is its lines.
        if not b.lines and abs(delta[2]) > TOLERANCE:
            yield Difference("width", name, f"{a.frame[2]:g}", f"{b.frame[2]:g}")
        lines = a.frame[3] / (b.frame[3] / b.lines) if b.lines else 0
        if b.lines and round(lines) != b.lines and abs(lines - round(lines)) < 0.15:
            yield Difference("lines", name, f"{lines:.0f}", str(b.lines))
        elif abs(delta[3]) > TOLERANCE:
            yield Difference("height", name, f"{a.frame[3]:g}", f"{b.frame[3]:g}")


def has_comparable_frames(ios, android):
    return abs(ios.width - android.width) < 0.5 and (android.variant != "germanLargestFont" or bool(reference.COMPARABLE.match(ios.text_size)))


def compare(ios, android, begin="", end=""):
    """What is different, and how far the places are apart: ([Difference], [largest distance of each element])."""
    theirs, ours, found = part(ios.elements, begin, end), android.elements, []
    pairs, missing, extra = match(theirs, ours)
    for index in missing:
        e = theirs[index]
        holder = next((o for o in ours if e.label and e.label in o.label), None)
        found.append(Difference("joined", e.name, e.role, f"part of {holder.name}") if holder else Difference("missing", e.name, e.role))
    for index in extra:
        e = ours[index]
        holder = next((o for o in theirs if e.label and e.label in o.label), None)
        found.append(Difference("apart", e.name, f"part of {holder.name}", e.role) if holder else Difference("extra", e.name, "", e.role))
    for there, here in pairs:
        a, b = theirs[there], ours[here]
        if a.label != b.label:
            found.append(Difference("text", a.name, a.label, b.label))
        if not tree.same_role(a.role, b.role):
            found.append(Difference("role", a.name, a.role, b.role))
        if a.value and b.value and a.value != b.value:
            found.append(Difference("value", a.name, a.value, b.value))
        if (a.enabled, a.selected) != (b.enabled, b.selected):
            state = lambda e: " ".join(filter(None, ("" if e.enabled else "disabled", "selected" if e.selected else ""))) or "plain"  # noqa: E731
            found.append(Difference("state", a.name, state(a), state(b)))
    for there, here in out_of_order(pairs):
        before = lambda items, index: items[index - 1].name if index else "the top"  # noqa: E731
        found.append(Difference("order", theirs[there].name, f"after {before(theirs, there)}", f"after {before(ours, here)}"))
    if ios.requests and android.requests and not begin and not end:
        found += [Difference("request", line, "asks", "does not ask") for line in ios.requests if line not in android.requests]
        found += [Difference("request", line, "does not ask", "asks") for line in android.requests if line not in ios.requests]
    distances = []
    if has_comparable_frames(ios, android):
        # "mg" may stand in three rows of a page, so words are only looked for in the element they are a part of.
        there_within, here_within = words_within(theirs, ios.texts), words_within(ours, android.texts)
        text_pairs = sorted((there_within[t][a], here_within[h][b]) for t, h in pairs
                            for a, b in match([ios.texts[n] for n in there_within[t]], [android.texts[n] for n in here_within[h]])[0])
        found += frame_differences(pairs, theirs, ours)
        moved = [(theirs[t].frame[1], ours[h].frame[1] - theirs[t].frame[1]) for t, h in pairs if theirs[t].frame[2:] != (0, 0)]
        found += frame_differences(text_pairs, ios.texts, android.texts, moved)
        distances = [max(abs(mine - other) for mine, other in zip(ours[h].frame, theirs[t].frame)) for t, h in pairs if not ours[h].lines]
    return list(dict.fromkeys(found)), distances


def captures(folder):
    """{capture: {variant: Screen}} of a test run."""
    found = collections.defaultdict(dict)
    for path in sorted(pathlib.Path(folder).glob("**/captures/*/*.json")):
        if path.stem in tree.VARIANTS:
            asked = path.parent / "probe" / f"asked-{path.stem}.jsonl"
            lines = asked.read_text(encoding="utf-8").splitlines() if asked.is_file() else []
            found[path.parent.name][path.stem] = tree.from_android(tree.load(path), tree.requests(map(json.loads, lines)))
    return found


def compare_all(folder, home=reference.HERE):
    """[(capture, variant, [Difference], distances)] for every capture both sides have."""
    theirs, ours, pairs = reference.trees(home), captures(folder), read_pairs(home)
    named = {pair.android for pair in pairs}
    pairs = pairs + [Pair(name, name) for name in ours if name in theirs and name not in named]
    out = []
    for pair in pairs:
        for variant, screen in sorted(ours.get(pair.android, {}).items()):
            if other := theirs.get(pair.ios, {}).get(variant):
                out.append((pair.android, variant, *compare(other, screen, pair.begin, pair.end)))
    return out


def fits(row, capture, variant, difference):
    return all(value == row[key] or fnmatch.fnmatchcase(value, row[key]) for key, value in (
        ("capture", capture), ("variant", variant), ("kind", difference.kind), ("what", difference.what)))


def check(folder, home=reference.HERE):
    """The problems, and one line of figures."""
    results, accepted, waiting = compare_all(folder, home), table("accepted", home), table("open", home)
    problems, used, still_open, distances = [], set(), set(), []
    for number, row in enumerate(accepted, 2):
        if len(row["reason"].split()) < 3:
            problems.append(f"accepted.tsv: {row['capture']} {row['kind']} {row['what']}: the reason is missing or says nothing")
    seen = {(capture, variant) for capture, variant, *_ in results}
    for capture, variant, found, far in results:
        distances += far
        fresh = []
        for difference in found:
            hits = [n for n, row in enumerate(accepted) if fits(row, capture, variant, difference)]
            used.update(hits)
            known = (capture, variant, difference.kind, difference.what)
            if known in {tuple(row.values()) for row in waiting}:
                still_open.add(known)
            elif not hits:
                fresh.append(difference)
        if fresh:
            more = [f"    and {len(fresh) - 25} more"] if len(fresh) > 25 else []
            problems.append(f"{capture}/{variant}: {len(fresh)} new difference(s)\n" + "\n".join([*(f"    {d}" for d in fresh[:25]), *more]))
    for row in waiting:
        if (row["capture"], row["variant"]) in seen and tuple(row.values()) not in still_open:
            problems.append(f"open.tsv: {' '.join(row.values())}: settled, take the line out")
    # A line with a glob for the variant is only known to be useless when every variant ran.
    whole = {v for _, v in seen} == set(tree.VARIANTS)
    for number, row in enumerate(accepted):
        if whole and number not in used and any(fnmatch.fnmatchcase(capture, row["capture"]) for capture, _ in seen):
            problems.append(f"accepted.tsv: {row['capture']} {row['variant']} {row['kind']} {row['what']}: no such difference any more, take the line out")
    near = sum(far <= TOLERANCE for far in distances)
    figures = f"{len(seen)} trees compared with the iPhone, {len(still_open)} open, {len(used)} accepted reasons used"
    if distances:
        figures += f"; {100 * near / len(distances):.1f} % of {len(distances)} blocks within {TOLERANCE:g} dp, {sum(far > FAR for far in distances)} further than {FAR:g}"
    return problems, figures


def write_open(folder, home=reference.HERE):
    accepted, rows, seen = table("accepted", home), set(), set()
    for capture, variant, found, _ in compare_all(folder, home):
        seen.add((capture, variant))
        rows |= {(capture, variant, d.kind, d.what) for d in found if not any(fits(row, capture, variant, d) for row in accepted)}
    rows |= {tuple(row.values()) for row in table("open", home) if (row["capture"], row["variant"]) not in seen}
    (home / "open.tsv").write_text("\n".join("\t".join(row) for row in [COLUMNS["open"], *sorted(rows)]) + "\n", encoding="utf-8")
    return len(rows)


def sheet(folder, bundle, out, named=None):
    """Both pictures of every pair and what the trees say, the worst first. Stays on this machine."""
    theirs, named, heard = collections.defaultdict(dict), named or {}, {}
    for path in bundle.rglob("*.png"):
        place = str(path.parent.relative_to(bundle))
        if place not in heard:
            heard[place] = f"{reference.language_heard(reference.exchanges(path.parent))} {place}"
        if variant := named.get(place) or reference.variant_of(place) or reference.variant_of(path.stem) or reference.variant_of(heard[place]):
            theirs[path.stem][variant] = path
    names = {pair.android: pair.ios for pair in read_pairs()}
    compared = {(capture, variant): found for capture, variant, found, _ in compare_all(folder)}
    ours = {(path.parent.name, path.stem): path for path in sorted(pathlib.Path(folder).glob("**/captures/*/*.png"))}
    pairs = [(capture, variant, path, theirs.get(names.get(capture, capture), {}).get(variant)) for (capture, variant), path in ours.items()]
    blocks = []
    for capture, variant, here, there in sorted((pair for pair in pairs if pair[3]), key=lambda pair: (-len(compared.get(pair[:2], ())), pair[:2])):
        found = compared.get((capture, variant))
        words = "no tree, only the picture" if found is None else "\n".join(map(str, found)) or "no difference"
        images = "".join(f'<img src="{html.escape(os.path.relpath(path, out.parent))}">' for path in (there, here))
        blocks.append(f"<h2>{html.escape(capture)} {variant}</h2><div>{images}<pre>{html.escape(words)}</pre></div>")
    out.write_text("<!doctype html><meta charset=utf-8><title>iPhone and Android</title><style>body{font:14px sans-serif;margin:24px}"
                   "div{display:flex;gap:16px;align-items:start}img{width:300px;border:1px solid #999}pre{white-space:pre-wrap;flex:1}</style>"
                   + "".join(blocks), encoding="utf-8")
    return len(blocks)


def main():
    arguments = sys.argv[1:]
    if not arguments or arguments[0] not in ("check", "open", "sheet") or arguments[0] == "sheet" and len(arguments) < 4:
        sys.exit(__doc__)
    folder = pathlib.Path(arguments[1]) if len(arguments) > 1 else PORT.parent
    if arguments[0] == "open":
        print(f"{write_open(folder)} differences are open")
    elif arguments[0] == "sheet":
        print(f"{sheet(folder, pathlib.Path(arguments[2]), pathlib.Path(arguments[3]), dict(pair.split('=', 1) for pair in arguments[4:]))} pairs")
    else:
        problems, figures = check(folder)
        print("\n".join([*problems, figures]))
        sys.exit(bool(problems))


if __name__ == "__main__":
    main()
