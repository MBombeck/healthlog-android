package dev.healthlog.android.testing

import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.Frame
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.HLClock
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The harness shows the phone it claims to show and writes down what is on it. */
class ScreenCaptureTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val words = mapOf("de" to "Größe und Gewicht", "en" to "Height and weight", "ko" to "키와 몸무게")

    @Test
    fun `writes picture and tree`() {
        var language = ""
        var now: Instant? = null
        var typeSize: DynamicTypeSize? = null
        val screen = capture("harness") {
            language = LocalConfiguration.current.locales[0].language
            now = HLClock.now()
            typeSize = LocalDynamicTypeSize.current
            val dark = isSystemInDarkTheme()
            val style = TextStyle(fontSize = 17.sp, color = if (dark) Color.White else Color.Black)
            Column(
                Modifier.fillMaxSize().background(if (dark) Color.Black else Color.White)
                    .windowInsetsPadding(WindowInsets.safeDrawing).testTag("page"),
            ) {
                BasicText(words.getValue(language), Modifier.padding(16.dp).semantics { heading() }, style)
                BasicText("Save", Modifier.testTag("save").height(44.dp).fillMaxWidth().clickable(role = Role.Button) {}, style)
                BasicText(
                    "Reminders",
                    Modifier.testTag("reminders").toggleable(value = true, enabled = false, role = Role.Switch) {}
                        .semantics { contentDescription = "Reminders on" },
                    style,
                )
                BasicText("Below", Modifier.offset(y = 2000.dp).testTag("below"), style)
            }
        }
        assertEquals(variant.language, language)
        assertEquals(Locale.getDefault(), variant.locale)
        assertEquals(MOMENT, now)
        assertEquals(variant.fontScale, screen.fontScale)
        val largest = variant == CaptureVariant.germanLargestFont
        assertEquals(if (largest) DynamicTypeSize.accessibility1 else DynamicTypeSize.large, typeSize)
        val words = words.getValue(language)
        assertTrue("a letter of \"$words\" is drawn as a box", words.all { it == ' ' || Paint().hasGlyph(it.toString()) })

        val page = screen.elements.single { it.id == "page" }.frame
        assertEquals("the page starts below the status bar", CaptureVariant.TOP_INSET.toDouble(), page.y, 0.4)
        assertEquals(
            "the page ends above the navigation bar",
            CaptureVariant.HEIGHT - CaptureVariant.BOTTOM_INSET.toDouble(), page.y + page.height, 0.4,
        )

        val save = screen.elements.single { it.id == "save" }
        assertEquals("button", save.role)
        assertEquals("Save", save.label)
        assertTrue(save.actionable)
        assertEquals(0.0, save.frame.x, 0.0)
        assertEquals(CaptureVariant.WIDTH.toDouble(), save.frame.width, 0.0)
        assertEquals(44.0, save.frame.height, 0.0)

        val heading = screen.elements.single { it.heading }
        assertEquals(words, heading.label)
        assertEquals(CaptureVariant.TOP_INSET + 16.0, heading.frame.y, 0.4)
        val line = screen.texts.first()
        assertEquals(1, line.lines)
        val size = if (largest) 29.0 else 17.0
        assertTrue("$line", line.frame.height in size..size * 1.5)

        val reminders = screen.elements.single { it.id == "reminders" }
        assertEquals("switch", reminders.role)
        assertEquals("Reminders on", reminders.label)
        assertEquals("1", reminders.value)
        assertFalse(reminders.enabled)
        assertFalse(screen.elements.single { it.id == "below" }.visible)
    }

    /** What is measured and never placed is not drawn. Everything that is placed counts, also where nobody can see or press it. */
    @Test
    fun `a control that is placed nowhere is left out and every other one stays`() {
        val screen = capture("harness-placed") {
            @Composable fun Control(id: String, modifier: Modifier = Modifier, enabled: Boolean = true) =
                BasicText(id, modifier.testTag(id).size(100.dp, 44.dp).clickable(enabled = enabled, role = Role.Button) {})
            Column {
                Layout({ Control("unplaced") }) { controls, constraints ->
                    controls.forEach { it.measure(constraints) }
                    layout(100, 100) {}
                }
                Box {
                    Control("covered")
                    Box(Modifier.size(200.dp).background(Color.Red).testTag("cover"))
                }
                Column(Modifier.height(66.dp).verticalScroll(rememberScrollState(initial = with(LocalDensity.current) { 22.dp.roundToPx() }))) {
                    for (id in listOf("half above", "whole", "scrolled away")) Control(id)
                }
                Control("disabled", enabled = false)
            }
        }
        val there = screen.elements.associateBy { it.id }
        assertEquals(setOf("covered", "cover", "half above", "whole", "scrolled away", "disabled"), there.keys)
        assertEquals("the upper half is scrolled away", there.getValue("whole").frame.y - 44, there.getValue("half above").frame.y, 0.4)
        assertFalse(there.getValue("scrolled away").visible)
        assertFalse(there.getValue("disabled").enabled)
    }

    @Test
    fun `files lie next to each other and match`() {
        val screen = capture("harness-files", moment = Instant.parse("2026-03-29T00:30:00Z"), zone = ZoneId.of("Europe/Berlin")) {
            BasicText("A", Modifier.offset(x = 10.dp, y = 20.dp).testTag("a"))
        }
        val picture = BitmapFactory.decodeFile("build/outputs/captures/harness-files/${variant.name}.png")
        assertEquals(CaptureVariant.WIDTH * 3, picture.width)
        assertEquals(CaptureVariant.HEIGHT * 3, picture.height)
        val tree = Json.parseToJsonElement(File("build/outputs/captures/harness-files/${variant.name}.json").readText()).jsonObject
        assertEquals("2026-03-29T00:30:00Z", tree.getValue("moment").jsonPrimitive.content)
        val element = tree.getValue("elements").jsonArray.single().jsonObject
        assertEquals("a", element.getValue("id").jsonPrimitive.content)
        val frame = screen.elements.single().frame
        assertEquals(Frame(10.0, 20.0, 0.0, 0.0), frame.copy(width = 0.0, height = 0.0))

        // The letter is in the picture, and it is where the tree says.
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        val ink = pixels.indices.filter { pixels[it] != pixels[0] }
        assertTrue("nothing was drawn", ink.isNotEmpty())
        val across = ink.map { it % picture.width / 3.0 }
        val down = ink.map { it / picture.width / 3.0 }
        assertTrue("$frame, drawn from ${across.min()} to ${across.max()}", across.all { it in frame.x - 1..frame.x + frame.width + 1 })
        assertTrue("$frame, drawn from ${down.min()} to ${down.max()}", down.all { it in frame.y - 1..frame.y + frame.height + 1 })
    }
}
