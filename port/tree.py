"""One captured screen, from the iPhone or from Android, in one form.

Both sides are read into the same `Screen`: what a screen reader finds
(`elements`) and the words that are part of one of them (`texts`), with frames
in points or dp from the top left corner. An element that is nothing but one
text knows its number of `lines`. port/reference/README.md describes the form of
the iPhone.
"""

import dataclasses
import json
import re
import unicodedata
import urllib.parse

VARIANTS = ("englishDark", "germanLight", "koreanLight", "germanLargestFont")

# XCUIElement.ElementType by its raw value, as XCUIElementTypes.h numbers them.
XCTEST = dict(enumerate((
    "any other application group window sheet drawer alert dialog button radioButton radioGroup checkBox disclosureTriangle popUpButton comboBox "
    "menuButton toolbarButton popover keyboard key navigationBar tabBar tabGroup toolbar statusBar table tableRow tableColumn outline outlineRow "
    "browser collectionView slider pageIndicator progressIndicator activityIndicator segmentedControl picker pickerWheel switch toggle link image "
    "icon searchField scrollView scrollBar staticText textField secureTextField datePicker textView menu menuItem menuBar menuBarItem map webView "
    "incrementArrow decrementArrow timeline ratingIndicator valueIndicator splitGroup splitter relevanceIndicator colorWell helpTag matte dockItem "
    "ruler rulerMarker grid levelIndicator cell layoutArea layoutItem handle stepper tab touchBar statusItem").split()))
# What both platforms mean by the same control. Compose has one word for all of a row.
SAME_ROLE = [
    {"button", "popUpButton", "menuButton", "toolbarButton", "tab", "radioButton", "link", "cell", "menuItem", "dropdownList"},
    {"switch", "toggle", "checkbox", "checkBox"},
    {"textField", "textView", "searchField"},
    {"staticText", "other", "image", "group", "cell", "progressIndicator", "activityIndicator", "navigationBar"},
]
CONTROLS = SAME_ROLE[0] | SAME_ROLE[1] | SAME_ROLE[2] | {"secureTextField", "slider", "stepper", "pickerWheel", "datePicker"}
# The phone itself and what holds the page together.
SKIPPED = {"statusBar", "keyboard", "scrollBar", "touchBar"}
# A bar of iOS calls itself by the title of the page, which is an element of its own.
SILENT = {"application", "window", "any", "navigationBar", "toolbar", "tabBar"}
# What differs between two runs of the same screen without meaning anything.
VOLATILE = [
    (re.compile(r"\d{4}-\d\d-\d\dT\d\d:\d\d(:\d\d(\.\d+)?)?(Z|[+-]\d\d:?\d\d)?"), "<time>"),
    (re.compile(r"(?i)\b[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\b"), "<id>"),
]


@dataclasses.dataclass
class Element:
    role: str
    id: str = ""
    label: str = ""
    value: str = ""
    frame: tuple = (0.0, 0.0, 0.0, 0.0)
    enabled: bool = True
    selected: bool = False
    lines: int = 0

    @property
    def is_control(self):
        return self.role in CONTROLS

    @property
    def said(self):
        return f"{self.label} {self.value}"

    @property
    def name(self):
        """What a person calls it in a report and in accepted.tsv."""
        return self.id or self.label or self.role


@dataclasses.dataclass
class Screen:
    name: str
    variant: str
    width: float
    height: float
    moment: str
    elements: list
    texts: list
    text_size: str = ""
    # What the app has asked its server since it was started, empty when nobody wrote it down.
    requests: list = dataclasses.field(default_factory=list)


def words(text):
    """The same text on both sides: composed, and any kind of space is a space."""
    return re.sub(r"\s+", " ", unicodedata.normalize("NFC", str(text or ""))).replace("\u200b", "").strip()


def same_role(one, other):
    return one == other or any(one in group and other in group for group in SAME_ROLE)


def rectangle(raw):
    """A frame however it was written: {x, y, width, height}, {X, Y, Width, Height}, {origin, size}, [[x, y], [w, h]] or four numbers."""
    if isinstance(raw, dict):
        flat = {key.lower(): value for key, value in raw.items()}
        if "origin" in flat:
            return rectangle([flat["origin"], flat["size"]])
        raw = [flat.get("x", 0), flat.get("y", 0), flat.get("width", 0), flat.get("height", 0)]
    if len(raw) == 2:
        parts = [list(part.values()) if isinstance(part, dict) else list(part) for part in raw]
        raw = parts[0] + parts[1]
    # SwiftUI gives an element that is not laid out an endless frame.
    return tuple(round(float(number), 1) if abs(float(number)) < 1e6 else 0.0 for number in raw)


def field(node, *names):
    for name in names:
        if node.get(name) not in (None, ""):
            return node[name]
    return ""


def role_name(raw):
    if number := re.fullmatch(r"(?:type-)?(\d+)", str(raw)):
        return XCTEST.get(int(number[1]), "other")
    text = re.sub(r"^\.?(XCUIElementType)?", "", str(raw))
    return text[:1].lower() + text[1:] or "other"


def element(node):
    traits = " ".join(map(str, field(node, "traits") or []))
    value = field(node, "value")
    return Element(
        role=role_name(field(node, "role", "type", "elementType")),
        id=words(field(node, "id", "identifier")),
        label=words(field(node, "label", "text", "title")),
        # An empty field says what would stand in it.
        value=words("" if value == node.get("placeholder") else value),
        frame=rectangle(field(node, "frame", "rect", "bounds") or [0, 0, 0, 0]),
        enabled=node.get("enabled", node.get("isEnabled", not node.get("disabled") and "notEnabled" not in traits)) not in (False, 0),
        selected=node.get("selected", node.get("isSelected", "selected" in traits)) in (True, 1),
        lines=int(node.get("lines") or 0),
    )


def is_scroll_indicator(e):
    """XCTest has no type of its own for it: a thin strip that says "0%"."""
    return e.role == "other" and not e.id and bool(re.fullmatch(r"\d+\s?%", e.value)) and min(e.frame[2:]) <= 30


def is_within(inner, outer, slack=1.0):
    (x, y, width, height), (left, top, wide, high) = inner, outer
    return x >= left - slack and y >= top - slack and x + width <= left + wide + slack and y + height <= top + high + slack


def walk(node, inside=None):
    """(element, nearest control above it), in the order of the tree."""
    here = element(node)
    if here.role in SKIPPED or is_scroll_indicator(here):
        return
    if here.role not in SILENT:
        yield here, inside
    below = here if here.is_control and here.role != "cell" else inside
    for child in node.get("children") or []:
        yield from walk(child, below)


def from_iphone(tree, name, variant, size, moment="", text_size="", requests=()):
    """The elements XCTest wrote down, nested or flat, as VoiceOver reads them."""
    roots = tree.get("elements") if isinstance(tree, dict) and "elements" in tree else tree
    elements, texts = [], []
    for root in roots if isinstance(roots, list) else [roots]:
        for found, inside in walk(root):
            # The words on a button are part of the button, and so is the switch in a switch.
            if inside and not found.id and found.label in inside.said and (found.role == "staticText" or found.role == inside.role):
                texts += [found] if found.role == "staticText" and found.label else []
                continue
            if found.id or found.label and found.role != "image" or found.is_control:
                elements.append(found)
    # A container without `children: .contain` hands its identifier to everything in it.
    seen, kept = {}, []
    for found in elements:
        outer = seen.setdefault(found.id, found) if found.id else found
        if outer is not found and not found.is_control and found.label == outer.label and is_within(found.frame, outer.frame):
            continue
        kept.append(found)
    return Screen(name, variant, *size, moment, kept, texts, text_size, list(requests))


def from_android(screen, requests=()):
    elements = [element(e) for e in screen["elements"]]
    texts = [Element("staticText", label=words(t["text"]), frame=rectangle(t["frame"]), lines=t["lines"]) for t in screen["texts"]]
    for one in elements:
        # Words that stand alone are an element themselves, not a part of one.
        if own := next((t for t in texts if t.label == one.label and is_within(t.frame, one.frame) and is_within(one.frame, t.frame)), None):
            one.lines = own.lines
            texts.remove(own)
    return Screen(screen["name"], screen["variant"], screen["width"], screen["height"], screen["moment"], elements, texts, requests=list(requests))


def whole(text):
    """The recorder of iOS writes 1 where the app has sent 1.0."""
    return int(float(text)) if float(text).is_integer() else float(text)


def request(entry):
    """`GET /api/labs?limit=5 {body}`, the same on both sides and at any time."""
    query = "&".join("=".join(pair) for pair in sorted(urllib.parse.parse_qsl(entry.get("query") or "", keep_blank_values=True)))
    body = entry.get("request")
    line = f"{entry['method']} {entry['path']}" + (f"?{query}" if query else "")
    if body not in (None, ""):
        line += " " + (body if isinstance(body, str) else json.dumps(json.loads(json.dumps(body), parse_float=whole), ensure_ascii=False, sort_keys=True))
    for pattern, stand_in in VOLATILE:
        line = pattern.sub(stand_in, line)
    return words(line)


def requests(entries):
    return sorted(set(map(request, entries)))


# In the repository a screen is a table: one line for each element and text, so a change of the iPhone reads in a pull request.

def cell(text):
    return str(text).replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")


def plain(text):
    return re.sub(r"\\(.)", lambda m: {"t": "\t", "n": "\n"}.get(m[1], m[1]), text)


def number(value):
    return f"{value:g}"


def written(screens):
    """The variants of one capture as text."""
    out = []
    for screen in sorted(screens, key=lambda s: s.variant):
        out.append("\t".join(("#", screen.variant, number(screen.width), number(screen.height), screen.moment, screen.text_size)))
        for kind, rows in (("element", screen.elements), ("text", screen.texts)):
            for e in rows:
                state = " ".join(filter(None, ("" if e.enabled else "disabled", "selected" if e.selected else "", f"lines={e.lines}" if e.lines else "")))
                out.append("\t".join((kind, " ".join(map(number, e.frame)), e.role, cell(e.id), cell(e.label), cell(e.value), state)))
        out += [f"request\t{cell(line)}" for line in screen.requests]
    return "\n".join(out) + "\n"


def parsed(text, name):
    screens = {}
    for line in text.splitlines():
        cells = line.split("\t")
        if cells[0] == "#":
            now = screens[cells[1]] = Screen(name, cells[1], float(cells[2]), float(cells[3]), cells[4], [], [], cells[5])
            continue
        if cells[0] == "request":
            now.requests.append(plain(cells[1]))
            continue
        kind, frame, role, id_, label, value, state = cells
        lines = re.search(r"lines=(\d+)", state)
        (now.elements if kind == "element" else now.texts).append(Element(
            role, plain(id_), plain(label), plain(value), tuple(map(float, frame.split())),
            "disabled" not in state, "selected" in state, int(lines[1]) if lines else 0))
    return screens


def load(path):
    return json.loads(path.read_text(encoding="utf-8"))
