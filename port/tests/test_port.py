import json
import pathlib
import struct
import sys
import tempfile
import unittest

PORT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PORT))

import examples  # noqa: E402
import forbidden  # noqa: E402
import portmap  # noqa: E402
import source  # noqa: E402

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

    def lost(self, swift, kotlin, keys=("Take now", "learn.guide.sleep", "%lld left", "mood"), omitted=()):
        return source.lost_facts(swift, kotlin, source.catalogue(keys), portmap.string_name, omitted)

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


class PortMap(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        self.port, self.ios = self.root / "port", self.root / "ios"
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
        portmap.acknowledge(self.ios, self.port)
        self.assertEqual(self.problems(), ["HealthLog/Models/Row.swift: changed since iOS 1.7.0, reference is iOS 1.7.2 (ported)"])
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


if __name__ == "__main__":
    unittest.main()
