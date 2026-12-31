import copy
import gzip
import json
import os
import pathlib
import struct
import sys
import tempfile
import unittest
from unittest import mock

PORT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PORT))
sys.path.insert(0, str(PORT.parent / "tools/ci"))

import accepted  # noqa: E402
import expected  # noqa: E402
import plan  # noqa: E402
import portmap  # noqa: E402
import probes  # noqa: E402
import reference  # noqa: E402
import shown  # noqa: E402
import source  # noqa: E402
import tree  # noqa: E402
import treediff  # noqa: E402
import wiring  # noqa: E402


def node(id="", role="button", label="", x=16, y=100, width=370, height=44, **more):
    return {"id": id, "role": role, "label": label, "frame": {"x": x, "y": y, "width": width, "height": height}, **more}


IPHONE = [
    node("page.title", "staticText", "Medikamente", y=60, height=41),
    node("card.lis", label="Lisinopril", y=120, height=174),
    node("card.nap", label="Naproxen", y=310, height=174),
    node("add", label="Hinzufügen", y=500),
]


class Folder(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)

    def write(self, path, content):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content if isinstance(content, str) else json.dumps(content), encoding="utf-8")
        return target


class Reference(Folder):
    def png(self, path, width, height):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sII", 13, b"IHDR", width, height))

    def test_a_folder_says_language_and_look(self):
        for name, variant in {
            "english-dark": "englishDark", "iphone-de-light": "germanLight", "ko-light": "koreanLight", "german-largest": "germanLargestFont", "de-ax1": "germanLargestFont",
            "de": "germanLight", "de-dark": None, "fr-light": None, "iphone": None,
        }.items():
            self.assertEqual(reference.variant_of(name), variant, name)

    def test_the_documented_form_is_taken_in(self):
        self.write("run/bundle.json", {"ios": "1.8.0", "width": 402, "height": 874, "moment": "2027-01-10T08:41:00Z"})
        self.write("run/german-light/00-meds-top.json", {"elements": [node("app", "application", children=IPHONE)]})
        self.write("run/german-dark/00-meds-top.json", {"elements": IPHONE})
        found, unused = reference.take(self.root / "run", target=self.root / "taken", root=self.root)
        self.assertEqual({name: len(screens) for name, screens in found.items()}, {"00-meds-top": 1})
        self.assertIn("german-dark/00-meds-top.json: no variant of ours", unused[0])
        screen = reference.trees(self.root / "taken")["00-meds-top"]["germanLight"]
        self.assertEqual([e.id for e in screen.elements], ["page.title", "card.lis", "card.nap", "add"])
        self.assertEqual((screen.width, screen.moment, (self.root / "taken/release").read_text()), (402, "2027-01-10T08:41:00Z", "1.8.0\n"))

    def test_a_second_language_joins_the_first(self):
        for folder in ("de-light", "en-dark"):
            self.write(f"{folder}/{folder}/a.json", {"width": 402, "height": 874, "elements": IPHONE})
            reference.take(self.root / folder, target=self.root / "taken", root=self.root)
        self.assertEqual(set(reference.trees(self.root / "taken")["a"]), {"germanLight", "englishDark"})

    def test_the_size_can_come_from_the_picture_and_roles_from_numbers(self):
        self.png("run/en-dark/a.png", 1206, 2622)
        self.write("run/en-dark/a.json", [{"identifier": "x", "elementType": 9, "label": "Take", "frame": [[16, 20], [44, 44]]}, {"type": "StaticText", "label": "Meds", "frame": [16, 80, 60, 20.3]}])
        found = reference.read(self.root / "run")[0]
        screen = found["a"][0]
        self.assertEqual((screen.width, screen.height), (402, 874))
        self.assertEqual([(e.role, e.label, e.frame) for e in screen.elements], [("button", "Take", (16, 20, 44, 44)), ("staticText", "Meds", (16, 80, 60, 20.3))])

    def test_the_description_of_xctest_is_enough(self):
        text = """Attributes: Application, 0x10, pid: 1, label: 'HealthLog'
Element subtree:
 →Application, 0x10, pid: 1, label: 'HealthLog'
    Window (Main), 0x11, {{0.0, 0.0}, {402.0, 874.0}}
      Button, 0x12, {{16.0, 120.0}, {370.0, 174.0}}, identifier: 'card.lis', label: 'Lisinopril, it's due', Selected
        StaticText, 0x13, {{32.0, 130.0}, {80.0, 20.3}}, label: 'due'
      StaticText, 0x14, {{16.0, 300.0}, {80.0, 20.3}}, label: 'Below', Disabled
"""
        self.write("run/en-dark/a.txt", text)
        self.png("run/en-dark/a.png", 1206, 2622)
        found = reference.read(self.root / "run")[0]
        screen = found["a"][0]
        self.assertEqual([(e.role, e.id, e.label, e.selected, e.enabled) for e in screen.elements],
                         [("button", "card.lis", "Lisinopril, it's due", True, True), ("staticText", "", "Below", False, False)])
        self.assertEqual([e.label for e in screen.texts], ["due"])

    def sweep(self, place, name, entries=(), taken="2026-12-24T08:00:30+00:00", width=402):
        """One picture as `QASweepScreenshotsTest` leaves it with HL_SWEEP_RECORD=1."""
        cards = [{"type": "button", "id": "card.lis", "label": "Lisinopril", "frame": [16, 120, 370, 174], "disabled": True, "children": [
                     {"type": "staticText", "label": "Lisinopril", "frame": [32, 130, 80, 20.3]}]},
                 {"type": "switch", "label": "Remind", "value": "1", "frame": [16, 300, 370, 44], "children": [{"type": "switch", "value": "1", "frame": [320, 306, 63, 28]}]},
                 {"type": "textField", "id": "note", "value": "A note", "placeholder": "A note", "frame": [16, 350, 370, 44]},
                 {"type": "type-57", "label": "Day", "frame": [16, 400, 370, 44]}, {"type": "other", "label": "Vertical scroll bar, 2 pages", "value": "0%", "frame": [369, 60, 30, 700]}]
        page = {"type": "application", "label": "HealthLog", "frame": [0, 0, width, 874], "children": [
            {"type": "navigationBar", "id": "Medications", "frame": [0, 60, width, 44], "children": [{"type": "staticText", "label": "Medications", "frame": [150, 70, 100, 20]}]},
            {"type": "scrollView", "frame": [0, 0, width, 874], "children": cards}, {"type": "other", "label": "away", "frame": [-1, -1, 0, 0]}]}
        path = self.write(f"run/{place}/{name}.tree.json", page)
        os.utime(path, (reference.seconds(taken),) * 2)
        if entries:
            self.write(f"run/{place}/{name}.http.jsonl", "".join(json.dumps(entry) + "\n" for entry in entries))

    @staticmethod
    def asked(at, path, answer, launch="one", method="GET", language="en", **more):
        return {"launch": launch, "at": f"2026-12-24T08:{at}Z", "method": method, "path": path, "status": 200, "contentType": "application/json",
                "requestHeaders": {"Accept-Language": language}, "response": answer, **more}

    def test_the_sweep_of_the_iphone_is_taken_in_as_it_is(self):
        first = [self.asked("00:01.100", "/api/labs", [], launch="before"), self.asked("00:20.500", "/api/medications", ["old"]),
                 self.asked("00:21.000", "/api/labs", [1], query="to=2026-12-24T08%3A00%3A21Z&limit=5")]
        second = [self.asked("01:10.000", "/api/medications/intake", {"id": 1}, method="POST", request={"takenAt": "2026-12-24T08:01:09Z", "id": "a"}),
                  self.asked("01:11.000", "/api/medications", ["new"]), self.asked("01:12.000", "/api/chat", "data: hi", contentType="text/event-stream")]
        self.sweep("iphone-dark", "00-meds-top", first)
        self.sweep("iphone-dark", "00-meds-scroll1", taken="2026-12-24T08:00:33+00:00")
        self.sweep("iphone-dark", "00-meds-taken", second, taken="2026-12-24T08:01:14+00:00")
        self.sweep("ipad13-portrait-dark", "00-meds-top", first, width=1032)
        self.sweep("iphone-ax5", "00-meds-top", [self.asked("00:20.500", "/api/medications", [], language="de")])
        self.write("app/src/test/kotlin/A.kt", 'sweep("00-meds-top"); sweep("00-meds-taken")')
        found, unused = reference.take(self.root / "run", version="1.8.0", target=self.root / "taken", root=self.root)
        self.assertEqual({name: sorted(s.variant for s in screens) for name, screens in found.items()},
                         {"00-meds-top": ["englishDark", "germanLargestFont"], "00-meds-scroll1": ["englishDark"], "00-meds-taken": ["englishDark"]})
        self.assertEqual(len(unused), 1)
        self.assertIn("no phone", unused[0])
        trees = reference.trees(self.root / "taken")
        screen, after = trees["00-meds-top"]["englishDark"], trees["00-meds-taken"]["englishDark"]
        self.assertEqual([(e.role, e.id, e.label, e.value, e.enabled) for e in screen.elements], [
            ("staticText", "", "Medications", "", True), ("button", "card.lis", "Lisinopril", "", False), ("switch", "", "Remind", "1", True),
            ("textField", "note", "", "", True), ("map", "", "Day", "", True), ("other", "", "away", "", True)])
        self.assertEqual((screen.width, screen.height, screen.moment), (402, 874, "2026-12-24T08:00:30Z"))
        # Only its own start of the app, everything until then, and nothing that differs between two runs.
        self.assertEqual(screen.requests, ["GET /api/labs?limit=5&to=<time>", "GET /api/medications"])
        self.assertEqual(trees["00-meds-scroll1"]["englishDark"].requests, screen.requests)
        self.assertIn('POST /api/medications/intake {"id": "a", "takenAt": "<time>"}', after.requests)
        self.assertEqual(trees["00-meds-top"]["germanLargestFont"].text_size, "ax5")
        world = json.loads(gzip.decompress((self.root / "testing/hermetic/captures/00-meds-taken/englishDark.json.gz").read_bytes()))
        self.assertEqual((world["moment"], world["zone"]), ("2026-12-24T08:01:14Z", "Europe/Berlin"))
        self.assertEqual(world["answers"]["/api/medications"], {"status": 200, "body": ["new"]})
        self.assertEqual(world["answers"]["POST /api/medications/intake"]["body"], {"id": 1})
        self.assertEqual(world["answers"]["/api/chat"], {"status": 200, "body": "data: hi", "type": "text/event-stream"})
        # No test of ours names it, so its answers stay outside.
        self.assertFalse((self.root / "testing/hermetic/captures/00-meds-scroll1").exists())

    def test_a_picture_that_lost_its_time_stays_without_requests(self):
        self.sweep("iphone-dark", "a", [self.asked("00:20.500", "/api/labs", [])], taken="2026-12-25T08:00:00+00:00")
        self.sweep("iphone-dark", "b", taken="2026-12-25T08:00:00+00:00")
        found = reference.read(self.root / "run")[0]
        self.assertEqual((found["a"][0].requests, found["a"][0].moment, found["b"][0].requests), (["GET /api/labs"], "2026-12-24T08:00:20Z", []))

    def test_the_table_loses_nothing(self):
        screen = tree.from_iphone(IPHONE + [node("odd", label="a\tb\\n\nc", selected=True, enabled=False, lines=2)], "a", "germanLight", (402, 874), "2027-01-10T08:41:00Z", "large", ["GET /api/labs", "POST /api/a {\"b\": \"c\\\\n\"}"])
        self.assertEqual(tree.parsed(tree.written([screen]), "a")["germanLight"], screen)


class TreeDiff(Folder):
    def setUp(self):
        super().setUp()
        self.ios = tree.from_iphone(copy.deepcopy(IPHONE), "list", "germanLight", (402, 874))
        self.android = copy.deepcopy(self.ios)

    def found(self):
        return [(d.kind, d.what) for d in treediff.compare(self.ios, self.android)[0]]

    def test_the_same_is_the_same(self):
        self.assertEqual(self.found(), [])

    def test_missing_extra_and_other_words(self):
        self.android.elements[3].label = "Neu"
        del self.android.elements[1]
        self.android.elements.append(tree.Element("button", "refresh", "Laden", frame=(0, 0, 44, 44)))
        self.assertEqual(self.found(), [("missing", "card.lis"), ("extra", "refresh"), ("text", "add")])

    def test_only_what_moved_in_the_order_is_named(self):
        self.android.elements.insert(0, self.android.elements.pop(3))
        self.assertEqual([what for kind, what in self.found() if kind == "order"], ["add"])

    def test_a_block_that_is_too_high_counts_once(self):
        for e in self.android.elements[2:]:
            e.frame = (e.frame[0], e.frame[1] + 6, *e.frame[2:])
        self.android.elements[1].frame = (*self.android.elements[1].frame[:3], 180)
        self.assertEqual(self.found(), [("height", "card.lis"), ("y", "card.nap")])
        self.android.elements[1].frame = (*self.ios.elements[1].frame[:3], 175.5)
        self.assertEqual(self.found(), [("y", "card.nap")])

    def test_lines_are_counted_from_the_height_of_one(self):
        self.ios.elements.append(tree.Element("staticText", label="Ein langer Satz", frame=(16, 600, 370, 40.7)))
        self.android.elements.append(tree.Element("staticText", label="Ein langer Satz", frame=(16, 600, 340, 61), lines=3))
        self.assertEqual(self.found(), [("lines", "Ein langer Satz")])
        # No number of lines is that high: it is a row the iPhone reads as one, and ours is only the words of it.
        self.ios.elements[-1].frame = (16, 600, 370, 72)
        self.assertEqual(self.found(), [("height", "Ein langer Satz")])

    def test_the_words_on_a_card_are_looked_for_on_that_card(self):
        def words(y, lines=0):
            return tree.Element("staticText", label="mg", frame=(300, y, 20, 20), lines=lines)

        for screen in (self.ios, self.android):
            screen.elements[1].label, screen.elements[2].value = "Lisinopril, 10 mg", "220 mg"
        self.ios.texts, self.android.texts = [words(130), words(320)], [words(320, 1), words(130, 1)]
        self.assertEqual(self.found(), [])
        self.android.texts[0].frame = (290, 320, 20, 20)
        self.assertEqual(self.found(), [("x", "mg")])

    def test_two_with_the_same_name_and_one_without(self):
        banner = {"id": "banner", "role": "other", "label": "Offline", "width": 370, "height": 44}
        nodes = [node(**banner, y=100), node(**banner, y=200), node(role="slider", y=300), node(**{**banner, "id": "banner", "height": 20}, y=110)]
        screen = tree.from_iphone(nodes, "a", "germanLight", (402, 874))
        # The fourth lies in the first: a container hands its name to what is in it.
        self.assertEqual([e.frame[1] for e in screen.elements], [100, 200, 300])
        self.assertEqual(treediff.compare(screen, copy.deepcopy(screen))[0], [])

    def test_what_is_read_together_is_not_simply_missing(self):
        self.ios.elements.append(tree.Element("staticText", label="Letzte Einnahme"))
        self.android.elements.append(tree.Element("staticText", label="Letzte Einnahme, heute"))
        self.assertEqual(self.found(), [("joined", "Letzte Einnahme"), ("extra", "Letzte Einnahme, heute")])

    def test_places_only_count_on_the_same_screen(self):
        self.ios.width = 440
        self.android.elements[1].frame = (0, 0, 1, 1)
        self.assertEqual(self.found(), [])
        self.ios.width, self.ios.variant, self.android.variant = 402, "germanLargestFont", "germanLargestFont"
        self.assertEqual(self.found(), [])
        self.ios.text_size = "UICTContentSizeCategoryAccessibilityM"
        self.assertTrue(self.found())

    def test_roles_that_mean_the_same(self):
        self.ios.elements[1].role = "cell"
        self.ios.elements[2].role = "switch"
        self.assertEqual(self.found(), [("role", "card.nap")])

    def captures(self, **changes):
        elements = [dict(element) for element in copy.deepcopy(IPHONE)]
        for index, change in changes.items():
            elements[int(index[1:])].update(change)
        self.write("app/build/outputs/captures/list/germanLight.json", {
            "name": "list", "variant": "germanLight", "width": 402, "height": 874, "moment": "", "elements": elements, "texts": []})

    def home(self, accepted_rows=(), open_rows=()):
        home = self.root / "reference"
        self.write("reference/trees/list.tsv", tree.written([self.ios]))
        self.write("reference/accepted.tsv", "\n".join(["\t".join(treediff.COLUMNS["accepted"]), *accepted_rows]) + "\n")
        self.write("reference/open.tsv", "\n".join(["\t".join(treediff.COLUMNS["open"]), *open_rows]) + "\n")
        return home

    def test_a_new_difference_is_red_until_somebody_explains_it(self):
        self.captures(_1={"label": "Lisinopril 10 mg"})
        problems, figures = treediff.check(self.root, self.home())
        self.assertIn("1 new difference", problems[0])
        self.assertIn("text     card.lis", problems[0])
        self.assertEqual(treediff.check(self.root, self.home(["list\t*\ttext\tcard.*\tthe dose stands beside the name here"]))[0], [])
        self.assertIn("the reason is missing", treediff.check(self.root, self.home(["list\t*\ttext\tcard.*\tok"]))[0][0])

    def test_an_open_difference_waits_and_leaves_when_it_is_settled(self):
        self.captures(_1={"label": "Lisinopril 10 mg"})
        home = self.home()
        self.assertEqual(treediff.write_open(self.root, home), 1)
        self.assertEqual(treediff.check(self.root, home)[0], [])
        self.captures()
        self.assertIn("settled, take the line out", treediff.check(self.root, home)[0][0])

    def test_without_a_reference_nothing_is_compared(self):
        self.captures()
        (self.root / "empty").mkdir()
        self.assertEqual(treediff.check(self.root, self.root / "empty")[0], [])

    def test_the_server_is_asked_for_the_same(self):
        self.ios.requests = ["GET /api/labs", "GET /api/medications"]
        self.assertEqual(self.found(), [])
        self.captures()
        self.write("app/build/outputs/captures/list/probe/asked-germanLight.jsonl", "".join(json.dumps(entry) + "\n" for entry in (
            {"method": "GET", "path": "/api/medications", "query": None, "request": None}, {"method": "GET", "path": "/api/medications"}, {"method": "GET", "path": "/api/me", "query": "b=2&a=1"})))
        self.android = treediff.captures(self.root)["list"]["germanLight"]
        self.assertEqual(self.found(), [("request", "GET /api/labs"), ("request", "GET /api/me?a=1&b=2")])

    def test_the_same_number_written_in_another_way(self):
        there = {"method": "POST", "path": "/api/labs", "query": "from=2026-12-24T08%3A00%3A21Z&limit=5", "request": {"value": 1, "other": 36.600000000000001, "note": "é"}}
        here = {"method": "POST", "path": "/api/labs", "query": "limit=5&from=2026-12-24T08:00:24.120Z", "request": {"note": "é", "other": 36.6, "value": 1.0}}
        self.assertEqual(tree.request(there), tree.request(here))
        self.assertEqual(tree.request(here), 'POST /api/labs?from=<time>&limit=5 {"note": "é", "other": 36.6, "value": 1}')

    def test_the_pictures_lie_side_by_side(self):
        self.captures()
        self.write("app/build/outputs/captures/list/germanLight.png", "ours")
        self.write("run/iphone/list.png", "theirs")
        out = self.root / "pairs.html"
        self.assertEqual(treediff.sheet(self.root, self.root / "run", out), 0)
        # The folder does not say its language, the requests beside the picture do.
        self.write("run/iphone/list.tree.json", {"type": "application"})
        self.write("run/iphone/list.http.jsonl", json.dumps({"at": "2026-12-24T08:00:00Z", "requestHeaders": {"Accept-Language": "de"}}) + "\n")
        self.assertEqual(treediff.sheet(self.root, self.root / "run", out), 1)
        self.assertIn('<img src="run/iphone/list.png"><img src="app/build/outputs/captures/list/germanLight.png">', out.read_text())
        self.assertEqual(treediff.sheet(self.root, self.root / "run", out, {"iphone": "koreanLight"}), 0)

    def test_a_part_of_a_longer_page(self):
        names = [e.id for e in treediff.part(self.ios.elements, "card.lis", "add")]
        self.assertEqual(names, ["card.lis", "card.nap"])


SCREEN = '''struct Page: View {
    var body: some View {
        VStack(alignment: .leading, spacing: HLSpace.sm) {
            Text("Take now").hlText(.rowTitle)
            Text("Later")
                .font(.hlCaption.weight(.semibold))
                .accessibilityIdentifier("page.later")
            if isOpen {
                HLButton("Save", size: .large) { save() }
                    .accessibilityIdentifier("page.save")
            }
        }
    }
}'''


class Expected(unittest.TestCase):
    def setUp(self):
        self.reader = expected.Reader.__new__(expected.Reader)
        self.reader.keys = {"Take now": {}, "Later": {}, "Save": {}}
        self.reader.android, self.reader.colors = {}, {}
        self.reader.roles = {"rowTitle": {"style": "subheadline", "weight": "medium", "tone": "primary"}}
        self.reader.fonts = {"hlCaption": ("caption", "")}
        self.reader.measures = {"HLSpace.sm": "8", "HLLayout.onboardingButtonHeight": "56"}

    def said(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.reader.ios = pathlib.Path(folder.name)
        (self.reader.ios / "Page.swift").write_text(SCREEN)
        return {(e.kind, e.what): e.value for e in self.reader.expectations("Page.swift")}

    def test_what_the_source_says_outright(self):
        said = self.said()
        self.assertEqual(said["font", "Take now"], (15, 500))
        self.assertEqual(said["font", "Later"], (12, 600))
        self.assertEqual(said["gap", "Take now | Later"], (8,))
        self.assertEqual(said["height", "page.save"], ("minHeight", 56))

    def test_a_capture_is_held_against_it(self):
        found = {key: [expected.Expectation(key[0], "Page", key[1], value)] for key, value in self.said().items() if key[0] != "color"}

        def text(words, y, size, weight):
            return {"text": words, "lines": 1, "size": size, "weight": weight, "frame": {"x": 0, "y": y, "width": 90, "height": 20}}

        screen = {"texts": [text("Take now", 0, 15, 500), text("Later", 28, 12, 600)], "elements": [node("page.save", height=56)]}
        self.assertEqual(list(expected.problems_in(screen, "englishDark", self.reader, found)), [])
        screen["texts"][0]["weight"], screen["texts"][1]["frame"]["y"], screen["elements"][0]["frame"]["height"] = 600, 32, 44
        self.assertEqual({(kind, what, wanted, here) for kind, what, wanted, here, _ in expected.problems_in(screen, "englishDark", self.reader, found)}, {
            ("font", "Take now", "15/500", "15/600"), ("gap", "Take now | Later", "8", "12.0"), ("height", "page.save", "minHeight 56", "44")})

    def test_a_run_of_some_modules_leaves_the_words_of_the_others(self):
        self.said()
        rows = {"Page.swift": {"status": "ported", "kotlin": "feature/a/src/main/kotlin/Page.kt"}}

        def words(modules):
            with mock.patch.object(expected, "Reader", lambda *_: self.reader), mock.patch.object(expected.portmap, "read_rows", lambda _: rows):
                return sorted(what for kind, what in expected.read(self.reader.ios, modules=modules)[1] if kind == "font")

        self.assertEqual(words(None), ["Later", "Take now"])
        self.assertEqual(words({"feature/a"}), ["Later", "Take now"])
        self.assertEqual(words({"feature/b"}), [])
        self.reader.android = {"later.of.another.page": {"de": "Later", "en": "Later"}}
        self.assertEqual(words({"feature/a"}), ["Take now"])
        self.assertEqual(words(None), ["Later", "Take now"])


class Probes(Folder):
    def test_dead_nameless_and_restless(self):
        self.write("app/build/outputs/captures/list/englishDark.json", {"elements": [node("row", actionable=True), node("ok", label="Save", actionable=True)]})
        self.write("app/build/outputs/captures/list/probe/touch.json", {
            "name": "list", "frames": 20, "scroll": {"HLPage (HLPage.kt:9)": 19}, "stopped": None,
            "touches": [{"what": "ok", "role": "Button", "effect": "none"}, {"what": "row", "role": "Button", "effect": "screen", "restless": {"Sheet (Sheet.kt:4)": 30, "designsystem.hlAnimation (A.kt:38)": 31}}]})
        self.write("app/build/outputs/captures/motion-row/probe/touch.json", {"name": "motion-row", "frames": 20, "scroll": {"A": 20}, "touches": []})
        found = {(kind, what) for kind, _, what, _ in probes.findings(self.root)}
        self.assertEqual(found, {("nameless", "row"), ("silent", "Button ok"), ("restless", "HLPage (HLPage.kt:9)"), ("restless", "Sheet (Sheet.kt:4)")})
        rows = [{"kind": kind, "capture": "*", "what": what, "reason": "is meant to be so"} for kind, what in found]
        self.assertEqual(probes.check(self.root, rows)[0], [])
        rows.append({"kind": "nameless", "capture": "*", "what": "gone", "reason": "is meant to be so"})
        self.assertIn("no longer needed", probes.check(self.root, rows)[0][0])
        self.assertEqual(probes.check(self.root, rows, partly=True)[0], [])
        self.assertEqual(len(probes.check(self.root, [], partly=True)[0]), 4)

    def test_a_touch_that_finds_nothing_this_time_keeps_its_line(self):
        for n in range(101):
            self.write(f"app/build/outputs/captures/page-{n}/probe/touch.json", {"name": f"page-{n}", "frames": 20, "scroll": {}, "touches": []})
        rows = [{"kind": kind, "capture": capture, "what": "x", "reason": "is meant to be so"} for kind in ("silent", "unseen") for capture in ("page-1*", "gone")]
        self.assertEqual([line.split(":")[1] for line in probes.check(self.root, rows)[0]], [" silent gone x", " unseen gone x"])

    def test_a_reason_is_required(self):
        path = self.write("probes.tsv", "kind\tcapture\twhat\treason\nsilent\t*\tx\tok\n")
        with self.assertRaises(SystemExit):
            probes.read_exceptions(path)


class Wiring(Folder):
    def test_a_callback_nobody_passes(self):
        self.write("app/src/main/kotlin/A.kt", '''@Composable
fun Row(title: String, onOpen: (() -> Unit)? = null, onHelp: () -> Unit = {}, now: () -> Instant = { HLClock.now() }, slot: (@Composable () -> Unit)? = null) {}
class Service { fun attachSink(sink: (Int) -> Unit) {} ; fun attachOther(sink: (Int) -> Unit) {} }
@Composable
fun Page(service: Service) { service.attachOther { }; Row("a", onHelp = { help(1, 2) }) }
''')
        self.write("app/src/test/kotlin/B.kt", 'val a = Row("a", onOpen = {})')
        self.assertEqual([(name, parameter) for _, name, parameter in wiring.unwired(self.root)], [("Row", "onOpen"), ("attachSink", "")])


class Shown(unittest.TestCase):
    def test_an_identifier_with_a_part_that_changes(self):
        names = shown.IDENTIFIER.findall('a.accessibilityIdentifier("med.take.\\(row.id(for: 1)).now").accessibilityIdentifier("plain")')
        self.assertEqual(names, ["med.take.\\(row.id(for: 1)).now", "plain"])
        self.assertTrue(shown.pattern(names[0]).fullmatch("med.take.lis.now"))
        self.assertFalse(shown.pattern(names[0]).fullmatch("med.take.now"))


class Wordless(Folder):
    def test_a_view_without_an_identifier_is_known_by_its_words(self):
        port, view = self.root / "port", "HealthLog/Screens/A/Note.swift"
        self.write(f"ios/{view}", 'struct Note: View { var body: some View { Text("Taken at %lld").padding() } }')
        self.write("ios/HealthLog/Resources/Localizable.xcstrings", {"strings": {"Taken at %lld": {"localizations": {"de": {"stringUnit": {"value": "Genommen um %lld"}}}}}})
        self.write("Note.kt", "")
        self.write("port/ios-ref", "version=1\n")
        self.write("port/map.tsv", "\t".join(portmap.COLUMNS) + f"\n{view}\tx\t1\tNote.kt\tported\ta\t\t\n")
        self.write("port/accepted/a.tsv", "# englishDark\n0 0 1 1\ttext=Genommen um 8 lines=1\n# germanLight\n0 0 1 1\ttext=Anders lines=1\n")
        self.assertEqual(shown.wordless(self.root / "ios", port), [view])
        self.write("port/accepted/a.tsv", "# germanLight\n0 0 1 1\ttext=Genommen um 8 lines=1\n")
        self.assertEqual(shown.wordless(self.root / "ios", port), [])


class Measures(unittest.TestCase):
    def test_gaps_and_styles_are_counted(self):
        swift = "VStack(spacing: HLSpace.sm) { }.padding(HLSpace.sm).hlText(.note); Spacer(minLength: HLSpace.xl); .font(.hlBody); .font(.hlIcon(HLIconSize.sm))"
        self.assertEqual(source.lost_measures(swift, "HLSpace.sm; HLTextRole.note; Font.hlBody; HLIconSize.sm * 0.9f"), ["HLSpace.sm 1 of 2"])
        self.assertEqual(source.lost_measures(swift, "HLSpace.sm * 2; HLTextRole.note; Font.hlBody; HLIconSize.sm"), [])


class Excuses(Folder):
    def test_a_line_without_a_name_or_a_reason(self):
        self.write("app/src/main/kotlin/A.kt", "// omitted: a: comes with its page\n// omitted: b\n// inlined: c: todo\n// omitted something\nval a = \"// omitted\"\n")
        self.assertEqual([line.split(":")[1] for line in portmap.careless_excuses(self.root)], ["2", "3", "4"])


class Accepted(Folder):
    def capture(self, variant, label):
        self.write(f"app/build/outputs/captures/list/{variant}.json", {"elements": [node("a", label=label)], "texts": []})

    def test_a_part_of_the_variants_leaves_the_others(self):
        store = self.root / "accepted"
        self.capture("germanLight", "Eins")
        self.capture("koreanLight", "하나")
        accepted.accept(self.root, store)
        (self.root / "app/build/outputs/captures/list/koreanLight.json").unlink()
        self.capture("germanLight", "Zwei")
        self.assertIn("germanLight", accepted.check(self.root, store, partly=True)[0])
        accepted.accept(self.root, store)
        self.assertEqual(accepted.check(self.root, store, partly=True), [])
        self.assertIn("하나", (store / "list.tsv").read_text())
        self.capture("englishDark", "One")
        self.assertEqual(accepted.check(self.root, store, partly=True), ["list/englishDark: nobody has accepted it"])


class Plan(Folder):
    def setUp(self):
        super().setUp()
        self.write("settings.gradle.kts", "".join(f'include("{name}")\n' for name in (":core", ":design", ":feature:a", ":feature:b", ":app", ":testing")))
        for name, uses in {
            "core": "", "design": 'api(project(":core"))', "feature/a": 'implementation(project(":design"))\ntestImplementation(project(":testing"))',
            "feature/b": 'implementation(project(":design"))\ntestImplementation(project(":testing"))', "testing": 'api(project(":design"))',
            "app": 'implementation(project(":feature:a"))\nimplementation(project(":feature:b"))\ntestImplementation(project(":testing"))',
        }.items():
            self.write(f"{name}/build.gradle.kts", uses)

    def affected(self, *changed):
        return plan.affected(changed, self.root)

    def test_what_a_change_can_reach(self):
        everything = {":core", ":design", ":feature:a", ":feature:b", ":app", ":testing"}
        self.assertEqual(self.affected("README.md", "port/map.tsv"), set())
        self.assertEqual(self.affected("feature/a/src/main/kotlin/A.kt"), {":feature:a", ":app"})
        self.assertEqual(self.affected("feature/a/src/test/kotlin/A.kt"), {":feature:a", ":app"})
        self.assertEqual(self.affected("design/src/main/kotlin/A.kt"), everything - {":core"})
        self.assertEqual(self.affected("testing/src/main/kotlin/A.kt"), everything - {":core", ":design"})
        self.assertEqual(self.affected("core/src/main/kotlin/A.kt"), everything)
        self.assertEqual(self.affected("gradle/libs.versions.toml"), everything)

    def test_a_branch_is_quick_and_main_is_whole(self):
        branch = plan.plan(["feature/a/src/main/kotlin/A.kt"], "touched", root=self.root)
        self.assertEqual((branch["variants"], branch["probes"], branch["build"]), (plan.QUICK, "false", "true"))
        self.assertEqual(json.loads(branch["matrix"])["include"], [{"part": "all", "tasks": ":app:testDebugUnitTest :feature:a:testDebugUnitTest"}])
        self.assertEqual(plan.plan(["README.md"], "touched", root=self.root)["build"], "false")
        # Only a list changed: the same questions as on main, answered from its cache.
        judged = plan.plan(["port/accepted/list.tsv"], "touched", root=self.root)
        self.assertEqual((judged["variants"], judged["full"]), ("", "true"))
        self.assertIn(":core:test", json.loads(judged["matrix"])["include"][0]["tasks"])

    def test_a_draft_only_compiles(self):
        draft = plan.plan(["core/src/main/kotlin/A.kt"], "compile", root=self.root)
        self.assertEqual((draft["tests"], draft["full"], draft["probes"]), ("false", "false", "false"))
        tasks = json.loads(draft["matrix"])["include"][0]["tasks"].split()
        self.assertEqual(len(tasks), 6)
        self.assertIn(":core:compileTestKotlin", tasks)
        self.assertIn(":feature:a:compileDebugUnitTestKotlin", tasks)
        self.assertEqual(plan.plan(["port/accepted/list.tsv"], "compile", root=self.root)["build"], "false")
        self.assertEqual(plan.plan([], "everything", root=self.root)["tests"], "true")

    def test_two_machines_share_what_takes_long(self):
        names = [f":m{n}" for n in range(30)]
        halves = plan.parts(names)
        self.assertEqual(sorted(task for half in halves for task in half["tasks"].split()), sorted(map(plan.task, names)))
        self.assertEqual(len(halves), 2)
        self.assertEqual(len(plan.parts(names, one_machine=True)), 1)


if __name__ == "__main__":
    unittest.main()
