import json
import pathlib
import struct
import subprocess
import sys
import tempfile
import unittest

PORT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PORT))

import accepted  # noqa: E402
import behind  # noqa: E402
import examples  # noqa: E402
import forbidden  # noqa: E402
import portmap  # noqa: E402
import source  # noqa: E402
import strings  # noqa: E402

SWIFT = '''// A comment
public struct Row: Codable {
    public let id: String /* nested /* comment */ */
    private let secret = "// not a comment"
    public enum Kind: String { case slot, adHoc = "ad_hoc" }
    @Entry var hlGap: Int = 0
    public var body: String {
        let local = "\\(id) \\("inner")"
        return local
    }
    public func load(
        from other: Row
    ) -> Bool { true }
}
'''
KOTLIN = '''data class Row(val id: String) {
    enum class Kind { slot, adHoc }
    fun load(from: Row) = true
}
val LocalHlGap = 0
'''


class Source(unittest.TestCase):
    def test_comments_and_layout_do_not_count(self):
        other = SWIFT.replace("// A comment\n", "").replace("    public let id", "\n\n  public let id").replace("(\n        from other: Row\n    )", "(from other: Row)")
        self.assertEqual(source.checksum(SWIFT), source.checksum(other))

    def test_code_and_texts_count(self):
        self.assertNotEqual(source.checksum(SWIFT), source.checksum(SWIFT.replace("adHoc", "adhoc")))
        self.assertNotEqual(source.checksum(SWIFT), source.checksum(SWIFT.replace("not a comment", "not  a comment")))
        self.assertNotEqual(source.checksum("let a = b"), source.checksum("leta = b"))

    def test_strings_with_interpolation_and_raw_strings(self):
        self.assertEqual(source.strip('let a = "x\\(f("y // z"))" // c'), 'let a = "x\\(f("y // z"))" ')
        self.assertEqual(source.strip('let a = #"a "quoted" // b"# // c'), 'let a = #"a "quoted" // b"# ')
        self.assertEqual(source.strip("val a = '\"' // c", kotlin=True), "val a = '\"' ")
        self.assertEqual(source.strip('val a = "${b["//"]}" // c', kotlin=True), 'val a = "${b["//"]}" ')

    def lost(self, swift, kotlin, keys=("Take now", "learn.guide.sleep", "%lld left", "mood"), omitted=(), views=()):
        return source.lost_facts(swift, kotlin, source.catalogue(keys), portmap.string_name, omitted, views)

    def test_two_of_three_is_a_loss(self):
        swift = "A().sensoryFeedback(.success, trigger: a).sensoryFeedback(.selection, trigger: b)"
        self.assertEqual(self.lost(swift, "performHapticFeedback(x)"), ["haptic 1 of 2"])
        self.assertEqual(self.lost(swift, "performHapticFeedback(x); performHapticFeedback(y)"), [])

    def test_sizes_count(self):
        swift = 'VStack(spacing: 12) { }.frame(minHeight: 180).padding(.top, 4)'
        self.assertEqual(self.lost(swift, "spacedBy(12.dp); heightIn(min = 180.dp); padding(top = 4.dp)"), [])
        self.assertEqual(self.lost(swift, "spacedBy(12.dp); heightIn(min = 60.dp); padding(top = 4.dp)"), ["size 180"])

    def test_every_block_of_the_app_counts(self):
        views = source.view_names(["struct Footer: View { }", "struct Box<Content: View>: View { }", "extension View { func hlGlow() -> some View { self } }", "struct Row: Codable { }"])
        self.assertEqual(views, {"Footer", "Box", "hlGlow"})
        swift = "struct Page: View { var body: some View { Box { Footer(loading: true) }.hlGlow() } }\nextension Footer { }"
        self.assertEqual(self.lost(swift, "", views=views), ["Box", "Footer", "hlGlow"])
        self.assertEqual(self.lost(swift, "Box { Footer(true) }; Modifier.hlGlow()", views=views), [])

    def test_a_curve_needs_its_numbers(self):
        for swift, right, wrong in (
            (".spring(response: 0.3, dampingFraction: 0.7)", "swiftUISpring(response = 0.3, dampingFraction = 0.7, visibilityThreshold = 1f)", "swiftUISpring(0.3, 0.85)"),
            (".snappy(duration: 0.22, extraBounce: 0.05)", "swiftUISnappy(0.22, 0.05)", "swiftUISnappy(0.22)"),
            (".hlAnimation(.easeOut(duration: 0.12), value: a)", "tween<Float>(120, easing = EaseOut)", "tween(120)"),
            (".easeIn(duration: 0.45).delay(0.35)", "tween(450, delayMillis = 170, easing = EaseIn)", "tween(450, easing = EaseOut)"),
        ):
            self.assertEqual(self.lost(swift, right), [], right)
            self.assertEqual(len(self.lost(swift, wrong)), 1, wrong)

    def test_what_a_file_says_and_does(self):
        swift = '''struct A: View {
            private var row: some View {
                Text("Take now").sensoryFeedback(.success, trigger: x).accessibilityIdentifier("med.take.\\(id)")
                Text("\\(count) left"); load("/api/medications/\\(id)/intake")
            }
        }'''
        kotlin = 'Text(stringResource(R.string.NAME)); haptics.performHapticFeedback(x); testTag("med.take.$id"); localized("%lld left", n); "/api/medications/$id/intake"'
        kotlin = kotlin.replace("NAME", portmap.string_name("Take now"))
        self.assertEqual(self.lost(swift, kotlin), [])
        self.assertEqual(self.lost(swift, ""), ["haptic", portmap.string_name("Take now"), portmap.string_name("%lld left"), "/api/medications/", "med.take."])
        self.assertEqual(self.lost(swift, "", omitted={"row"}), [])

    def test_only_what_ships_counts(self):
        self.assertEqual(self.lost('#if DEBUG\nText("Take now")\n#endif\n#Preview { Text("Take now") }\nstruct APreview: View { let a = "Take now" }', ""), [])
        self.assertEqual(self.lost('let raw = "mood"; let key = "learn.guide.sleep"', '"learn.guide.$slug"'), [])

    def test_declared_names(self):
        self.assertEqual(source.declared_names(SWIFT), ["Kind", "Row", "adHoc", "hlGap", "id", "load", "slot"])


class SmallPort(unittest.TestCase):
    """One Swift file and one Kotlin file."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        self.port, self.ios = self.root / "port", self.root / "ios"
        self.main = self.root / "core/src/main/kotlin"
        self.main.mkdir(parents=True)
        (self.ios / "HealthLog/Models").mkdir(parents=True)
        self.port.mkdir()
        self.swift = self.ios / "HealthLog/Models/Row.swift"
        self.swift.write_text(SWIFT)
        (self.root / "Row.kt").write_text(KOTLIN)
        (self.port / "scope.txt").write_text("# all\nHealthLog/Models/*.swift\n")
        self.reference("1.7.0")
        (self.port / "map.tsv").write_text("\t".join(portmap.COLUMNS) + "\n")
        portmap.fill(self.ios, self.port)

    def reference(self, version, complete="false"):
        (self.port / "ios-ref").write_text(f"# c\nversion={version}\nfirst_pass_complete={complete}\n")

    def edit(self, **cells):
        rows = portmap.read_rows(self.port)
        rows["HealthLog/Models/Row.swift"].update(cells)
        portmap.write_rows(rows, self.port)

    def problems(self):
        return portmap.check(self.ios, self.port)


class PortMap(SmallPort):
    def test_a_filled_map_is_clean_and_may_be_open_until_the_first_pass_is_complete(self):
        self.assertEqual(self.problems(), [])
        self.reference("1.7.0", complete="true")
        self.assertIn("still open", self.problems()[0])

    def test_a_new_swift_file_needs_a_row(self):
        (self.ios / "HealthLog/Models/New.swift").write_text("struct New {}")
        self.assertEqual(self.problems(), ["HealthLog/Models/New.swift: no row in map.tsv"])

    def test_no_swift_file_goes_unnoticed(self):
        (self.ios / "HealthLog/Screens").mkdir()
        (self.ios / "HealthLog/Screens/New.swift").write_text("struct New {}")
        self.assertEqual(self.problems(), ["HealthLog/Screens/New.swift: scope.txt does not say what happens to it"])
        scope = self.port / "scope.txt"
        scope.write_text(scope.read_text() + "later S6 1: HealthLog/Screens/*.swift\n")
        self.assertEqual(self.problems(), [])
        (self.ios / "HealthLog/Screens/Newer.swift").write_text("struct Newer {}")
        self.assertIn("matches 2 Swift files, not 1", self.problems()[0])

    def test_exactly_the_changed_file_is_named_until_it_is_done(self):
        (self.ios / "HealthLog/Models/Same.swift").write_text("struct Same {}")
        portmap.fill(self.ios, self.port)
        self.edit(status="ported", kotlin="Row.kt")
        self.reference("1.7.2")
        self.swift.write_text(SWIFT.replace('"ad_hoc"', '"adhoc"'))
        self.assertIn("1 row(s) did not change and still name an older iOS; run ack", self.problems())
        portmap.acknowledge(self.ios, self.port)
        self.assertEqual(self.problems(), ["HealthLog/Models/Row.swift: changed since iOS 1.7.0, reference is iOS 1.7.2 (ported)"])
        self.edit(status="deferred", note="later")
        portmap.acknowledge(self.ios, self.port)
        self.assertIn("deferred, but Row.kt exists", self.problems()[0])
        self.edit(status="ported", note="")
        portmap.settle(self.ios, ["HealthLog/Models/Row.swift"], self.port, status="ported")
        self.assertEqual(self.problems(), [])

    def test_ported_needs_the_file_and_every_name(self):
        self.edit(status="ported", kotlin="Gone.kt")
        self.assertIn("missing: Gone.kt", self.problems()[0])
        self.edit(kotlin="Row.kt")
        self.assertEqual(self.problems(), [])
        kotlin = self.root / "Row.kt"
        kotlin.write_text(KOTLIN.replace("fun load(from: Row) = true", "// fun load"))
        self.assertIn("ported without load;", self.problems()[0])
        self.assertNotIn("ad_hoc", self.problems()[0])
        kotlin.write_text(kotlin.read_text() + "// omitted: load: the server does it\n")
        self.assertEqual(self.problems(), [])

    def test_a_file_that_exists_is_not_deferred(self):
        self.edit(status="deferred", kotlin="Row.kt", note="comes later")
        self.assertEqual(self.problems(), ["HealthLog/Models/Row.swift: deferred, but Row.kt exists; it is ported or adapter"])
        self.edit(kotlin="Planned.kt")
        self.assertEqual(self.problems(), [])

    def test_a_kotlin_file_nobody_names(self):
        self.edit(status="ported", kotlin="Row.kt")
        (self.main / "Row.kt").write_text("")
        (self.main / "Own.kt").write_text("")
        first, second = self.problems()
        self.assertIn("core/src/main/kotlin/Own.kt: no row names it; add it", first)
        self.assertIn("core/src/main/kotlin/Row.kt: no row names it, but HealthLog/Models/Row.swift carries its name", second)
        (self.port / "android-only.txt").write_text("core/src/main/**/Own.kt: only here\ncore/src/main/**/Gone.kt: gone\n")
        self.assertIn("android-only.txt: core/src/main/**/Gone.kt matches no file", self.problems())
        self.assertFalse([p for p in self.problems() if "Own.kt: no row" in p])

    def test_inlined_excuses_the_name_and_nothing_else(self):
        self.swift.write_text('struct Row { func load() { ask("/api/rows") } }')
        self.edit(status="ported", kotlin="Row.kt", checksum="")
        portmap.fill(self.ios, self.port)
        kotlin = self.root / "Row.kt"
        kotlin.write_text("class Row // omitted: load: later\n")
        self.assertEqual(self.problems(), [])
        kotlin.write_text("class Row // inlined: load: in the caller\n")
        self.assertIn("ported without /api/rows", self.problems()[0])
        kotlin.write_text('class Row { val path = "/api/rows" } // inlined: load: in the caller\n')
        self.assertEqual(self.problems(), [])

    def test_done_needs_a_change_or_a_reason(self):
        def git(*command):
            subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "-C", str(self.root), *command], check=True, capture_output=True)

        self.edit(status="ported", kotlin="Row.kt")
        git("init", "-b", "main")
        git("add", "-A")
        git("commit", "-m", "before")
        self.reference("1.7.2")
        self.swift.write_text(SWIFT.replace('"ad_hoc"', '"adhoc"'))
        path = "HealthLog/Models/Row.swift"
        with self.assertRaises(SystemExit):
            portmap.settle(self.ios, [path], self.port, status="ported", base="main")
        # Written into the map by hand, the check against the base finds it.
        portmap.settle(self.ios, [path], self.port, status="ported")
        self.assertIn("settled for iOS 1.7.2, but its Kotlin files did not change", portmap.check(self.ios, self.port, base="main")[0])
        self.edit(checksum="0" * 16)
        portmap.settle(self.ios, [path], self.port, status="ported", base="main", unchanged="the raw value is not used")
        self.assertEqual(portmap.check(self.ios, self.port, base="main"), [])
        self.assertIn("iOS 1.7.2 needs no change here: the raw value is not used", portmap.read_rows(self.port)[path]["note"])
        # The branch goes on to the next release, which leaves this file alone: the reason still stands.
        self.reference("1.7.3")
        portmap.acknowledge(self.ios, self.port)
        self.assertEqual(portmap.check(self.ios, self.port, base="main"), [])

    def test_values_of_another_release_are_stale(self):
        values = self.port / "vectors/values"
        values.mkdir(parents=True)
        (values / "a.json").write_text("{}")
        self.assertIn("computed from the source of iOS an unknown release", self.problems()[0])
        portmap.stamp(self.ios, [str(values / "a.json")], self.port)
        self.assertEqual(self.problems(), [])
        (values / "a.json").write_text("[]")
        self.assertIn("changed by hand", self.problems()[0])
        portmap.stamp(self.ios, [str(values / "a.json")], self.port)
        (self.ios / "HealthLog/Models/Other.swift").write_text("struct Other {}")
        portmap.fill(self.ios, self.port)
        self.assertIn("port/vectors/values/a.json: computed from the source of iOS 1.7.0", self.problems()[0])

    def test_a_reason_is_required(self):
        self.edit(status="dropped")
        self.assertIn("dropped without a reason", self.problems()[0])

    def test_a_removed_swift_file_is_named(self):
        self.swift.unlink()
        (self.ios / "HealthLog/Models/Other.swift").write_text("")
        self.assertIn("HealthLog/Models/Row.swift: no longer part of iOS 1.7.0", self.problems())

    def test_string_names(self):
        names = json.loads((PORT / "vectors/values/string-names.json").read_text())
        self.assertEqual({key: portmap.string_name(key) for key in names}, names)


class Behind(SmallPort):
    """The list of known differences: each way to let one more through fails."""

    path = "HealthLog/Models/Row.swift"

    def setUp(self):
        super().setUp()
        self.edit(status="ported", kotlin="Row.kt", checksum="0" * 16)
        (self.ios / "HealthLog/Models/Other.swift").write_text("struct Other {}")
        portmap.fill(self.ios, self.port)
        self.git("init", "-b", "main")
        self.list()
        self.git("add", "-A")
        self.git("commit", "-m", "before")

    def git(self, *command):
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "-C", str(self.root), *command], check=True, capture_output=True)

    def around(self):
        return self.ios, portmap.read_rows(self.port), portmap.fingerprint(self.ios), self.port

    def list(self):
        behind.write(self.problems(), *self.around())

    def judged(self, base="main"):
        return behind.judge(self.problems(), *self.around(), base=base)

    def append(self, *cells):
        with (self.port / behind.NAME).open("a") as file:
            file.write("\t".join(cells) + "\n")

    def test_what_is_listed_passes_and_is_counted(self):
        self.assertEqual(self.judged(), ([], 1))

    def test_a_new_difference_fails(self):
        (self.ios / "HealthLog/Models/New.swift").write_text("struct New {}")
        self.assertEqual(self.judged(), (["HealthLog/Models/New.swift: no row in map.tsv"], 1))

    def test_a_listed_one_that_changed_on_either_side_fails(self):
        kotlin = self.root / "Row.kt"
        for file, text in ((self.swift, SWIFT + "let more = 1\n"), (kotlin, KOTLIN + "val more = 1\n")):
            before = file.read_text()
            file.write_text(text)
            (problem,), listed = self.judged()
            self.assertIn("one side has changed since: settle it", problem)
            self.assertEqual(listed, 0)
            file.write_text(before)
        self.assertEqual(self.judged(), ([], 1))

    def test_a_settled_one_that_is_still_listed_fails(self):
        portmap.settle(self.ios, [self.path], self.port, status="ported")
        self.assertIn("not a problem any more", self.judged()[0][0])
        self.list()
        self.assertEqual(self.judged(), ([], 0))
        self.assertEqual(behind.read(self.port), [])

    def test_an_additional_or_altered_line_fails(self):
        self.edit(kotlin="Gone.kt")
        rows = portmap.read_rows(self.port)
        (line,) = {behind.entry(problem, *self.around()) for problem in self.problems()}
        (self.port / behind.NAME).write_text("\t".join(behind.COLUMNS) + "\n")
        self.append(*line)
        self.assertEqual(self.judged(base=None), ([], 1), "in itself the list is right")
        self.assertIn("new or altered in behind.tsv", self.judged()[0][0])
        self.assertEqual(rows, portmap.read_rows(self.port))
        self.append(*line)
        self.assertIn("HealthLog/Models/Row.swift: twice in behind.tsv", self.judged()[0])

    def test_the_command_never_adds_a_line(self):
        (self.ios / "HealthLog/Models/New.swift").write_text("struct New {}")
        self.list()
        self.assertEqual([line[0] for line in behind.read(self.port)], [self.path])

    def test_only_a_swift_file_or_values_from_swift_can_be_listed(self):
        for problem in ("scope.txt: HealthLog/Models/*.swift matches no Swift file", "core/src/main/kotlin/Own.kt: no row names it", "2 row(s) did not change"):
            self.assertIsNone(behind.entry(problem, *self.around()))


class Accepted(unittest.TestCase):
    def test_a_change_is_named_and_a_rounding_is_not(self):
        with tempfile.TemporaryDirectory() as folder:
            root = pathlib.Path(folder)
            tree = root / "app/build/outputs/captures/list/germanLight.json"
            tree.parent.mkdir(parents=True)

            def capture(label, x):
                frame = {"x": x, "y": 0, "width": 10, "height": 10}
                tree.write_text(json.dumps({"elements": [{"id": "a", "label": label, "frame": frame}], "texts": []}))

            capture("Take", 5)
            self.assertEqual(accepted.check(root, root / "accepted"), ["list: nobody has accepted it"])
            accepted.accept(root, root / "accepted")
            capture("Take", 6.4)
            self.assertEqual(accepted.check(root, root / "accepted"), [])
            capture("Take", 9)
            self.assertIn("~ id=a label=Take  5 0 10 10 -> 9 0 10 10", accepted.check(root, root / "accepted")[0])
            capture("Skip", 5)
            self.assertIn("+ id=a label=Skip", accepted.check(root, root / "accepted")[0])
            tree.unlink()
            self.assertEqual(accepted.check(root, root / "accepted"), ["list: accepted, but no longer captured; delete port/accepted/list.tsv"])

    def test_a_text_without_room_is_named_even_when_somebody_accepted_it(self):
        with tempfile.TemporaryDirectory() as folder:
            root = pathlib.Path(folder)
            tree = root / "app/build/outputs/captures/list/germanLargestFont.json"
            tree.parent.mkdir(parents=True)

            def capture(width, lines):
                text = {"text": "Not now", "frame": {"x": 0, "y": 0, "width": width, "height": 90}, "lines": lines, "size": 15}
                tree.write_text(json.dumps({"fontScale": 2, "elements": [], "texts": [text]}))
                accepted.accept(root, root / "accepted")
                return accepted.check(root, root / "accepted")

            self.assertEqual(capture(31, 5), ["list/germanLargestFont: 'Not now' is squeezed into 5 lines of 31 dp"])
            self.assertEqual(capture(90, 5), [])
            self.assertEqual(capture(31, 2), [])

    def test_a_page_that_still_loads_is_named_so(self):
        def capture(name, **element):
            with tempfile.TemporaryDirectory() as folder:
                root = pathlib.Path(folder)
                place = root / "app/build/outputs/captures" / name
                place.mkdir(parents=True)
                row = {"role": "other", "frame": {"x": 0, "y": 0, "width": 9, "height": 9}} | element
                (place / "englishDark.json").write_text(json.dumps({"elements": [row], "texts": []}))
                return len(accepted.loading(root))

        self.assertEqual(capture("labs", label="Loading"), 1)
        self.assertEqual(capture("labs", id="skeleton.rect"), 1)
        self.assertEqual(capture("labs", role="progressIndicator"), 1)
        self.assertEqual(capture("labs", role="progressIndicator", value="0.4"), 0)
        self.assertEqual(capture("labs", id="insights.mood.loading"), 1)
        self.assertEqual(capture("labs-loading", label="Loading"), 0)
        self.assertEqual(capture("labs", label="Could not be loaded"), 0)


class Forbidden(unittest.TestCase):
    def kotlin(self, line, path="feature/medications/src/main/kotlin/A.kt"):
        return forbidden.problems_in(path, line.encode())

    def test_material_and_look_alikes(self):
        self.assertTrue(self.kotlin("import androidx.compose.material3.Button"))
        self.assertTrue(self.kotlin("import io.github.alexzhirkevich.cupertino.CupertinoButton"))
        self.assertFalse(self.kotlin("import androidx.compose.foundation.text.BasicText"))
        self.assertFalse(self.kotlin("// import androidx.compose.material3.Button"))
        self.assertFalse(self.kotlin('val a = "androidx.compose.material3"'))
        self.assertTrue(forbidden.problems_in("gradle/libs.versions.toml", b'm3 = { module = "androidx.compose.material3:material3" }'))
        self.assertTrue(forbidden.problems_in("app/build.gradle.kts", b'implementation("io.github.ienground:compose-hig:27")'))

    def test_calls_that_differ_from_swift(self):
        self.assertTrue(self.kotlin("val a = Instant.now()"))
        self.assertTrue(self.kotlin("val a = x.roundToInt()"))
        self.assertFalse(self.kotlin("val a = x.roundToInt() // allowed: a pixel position"))
        self.assertFalse(self.kotlin("val a = Instant.now()", path="testing/src/main/kotlin/A.kt"))
        self.assertTrue(self.kotlin("import android.content.Context", path="core/src/main/kotlin/A.kt"))
        self.assertFalse(self.kotlin("import androidx.compose.runtime.State", path="core/src/main/kotlin/A.kt"))
        self.assertTrue(self.kotlin("import androidx.compose.ui.Modifier", path="core/src/main/kotlin/A.kt"))

    def test_haptics_go_by_their_meaning(self):
        raw = "haptics.performHapticFeedback(HapticFeedbackType.Confirm)"
        self.assertTrue(self.kotlin(raw))
        self.assertFalse(self.kotlin("haptics.performHapticFeedback(HLHaptic.success)"))
        self.assertFalse(self.kotlin(raw, path="designsystem/src/main/kotlin/HLHaptic.kt"))
        self.assertTrue(self.kotlin(raw, path="designsystem/src/main/kotlin/DatePicker.kt"))

    def test_the_files_that_still_name_a_raw_haptic_get_fewer(self):
        for name in forbidden.RAW_HAPTICS:
            found = list(forbidden.ROOT.glob(f"*/**/src/main/**/{name}"))
            self.assertTrue(any("HapticFeedbackType." in path.read_text() for path in found), f"{name} names no raw type any more; take it off the list")

    def font(self, family):
        name = family.encode("utf-16-be")
        table = struct.pack(">HHH", 0, 1, 18) + struct.pack(">6H", 3, 1, 1033, 1, len(name), 0) + name
        return struct.pack(">4sHHHH", b"\0\1\0\0", 1, 0, 0, 0) + struct.pack(">4sIII", b"name", 0, 28, len(table)) + table

    def test_fonts_by_their_inner_name(self):
        path = "designsystem/src/main/res/font/text.ttf"
        self.assertFalse(forbidden.problems_in(path, self.font("Inter")))
        self.assertIn("SF Pro Text", forbidden.problems_in(path, self.font("SF Pro Text"))[0])

    def test_exported_symbols(self):
        self.assertTrue(forbidden.problems_in("a/pills.svg", b"<!--Generator: Apple Native CoreSVG 232.5-->"))
        self.assertTrue(forbidden.problems_in("a/Icons.xcassets/pills.symbolset/pills.svg", b"<svg/>"))
        self.assertFalse(forbidden.problems_in("a/pills.xml", b"<vector/>"))


class Examples(unittest.TestCase):
    def test_the_rulebook_shows_the_compiled_code(self):
        self.assertEqual(examples.outdated(), [])

    def test_regions_may_nest(self):
        text = "// region a\n    one\n    // region b\n    two\n    // endregion\n// endregion\n"
        self.assertEqual(examples.region(text, "a"), "one\ntwo")
        self.assertEqual(examples.region(text, "b"), "two")



class Corrections(unittest.TestCase):
    def test_a_choice_follows_the_number_before_it(self):
        unit = strings.corrected("Из %1$@ за {последний|последние|последние} %2$lld {день|дня|дней}")
        (_, forms), = strings.entries("insights.provenance %@ %lld", unit, 2)[0]
        self.assertEqual(strings.entries("insights.provenance %@ %lld", unit, 2)[1], [2])
        self.assertEqual(forms["one"], "Из %1$s за последний %2$s день")
        self.assertEqual(forms["many"], "Из %1$s за последние %2$s дней")
        self.assertEqual(forms["other"], forms["few"])
        self.assertEqual(strings.corrected("%lld {seizure is|seizures are} listed")["variations"]["plural"]["one"], {"stringUnit": {"value": "%lld seizure is listed"}})

    def test_a_correction_ends_when_ios_says_something_else(self):
        def catalogue(text):
            return {"a": {"localizations": {"ru": {"stringUnit": {"state": "translated", "value": text}}}}}

        corrections = {"a": {"why": "wrong", "ru": {"ios": "Период", "text": "Менструация"}}}
        texts = catalogue("Период")
        strings.correct(texts, corrections)
        self.assertEqual(texts["a"]["localizations"]["ru"], {"stringUnit": {"value": "Менструация"}})
        with self.assertRaises(SystemExit):
            strings.correct(catalogue("Менструация"), corrections)

    def test_a_text_ios_dropped_goes_with_its_last_reader(self):
        # The sheet of a medication reads the first one, nobody the second.
        self.assertEqual([], list(strings.unread(["med.add.title"])))
        self.assertEqual(1, len(list(strings.unread(["med.add.title", "a text of no page"]))))


if __name__ == "__main__":
    unittest.main()
