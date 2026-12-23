package dev.healthlog.android.testing

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        val screen = capture("harness") {
            language = LocalConfiguration.current.locales[0].language
            now = HLClock.now()
            val dark = isSystemInDarkTheme()
            val style = TextStyle(fontSize = 17.sp, color = if (dark) Color.White else Color.Black)
            Column(
                Modifier.fillMaxSize().background(if (dark) Color.Black else Color.White).windowInsetsPadding(WindowInsets.safeDrawing),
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

        val save = screen.elements.single { it.id == "save" }
        assertEquals("button", save.role)
        assertEquals("Save", save.label)
        assertTrue(save.actionable)
        assertEquals(0.0, save.frame.x, 0.0)
        assertEquals(CaptureVariant.WIDTH.toDouble(), save.frame.width, 0.0)
        assertEquals(44.0, save.frame.height, 0.0)

        val heading = screen.elements.first()
        assertEquals(words[variant.language], heading.label)
        assertTrue(heading.heading)
        assertEquals("the first line starts below the status bar", CaptureVariant.TOP_INSET + 16.0, heading.frame.y, 0.4)
        val line = screen.texts.first()
        assertEquals(1, line.lines)
        assertTrue("17 pt text, doubled at the largest size: $line", line.frame.height in 17.0 * variant.fontScale..26.0 * variant.fontScale)

        val reminders = screen.elements.single { it.id == "reminders" }
        assertEquals("switch", reminders.role)
        assertEquals("Reminders on", reminders.label)
        assertEquals("1", reminders.value)
        assertFalse(reminders.enabled)
        assertFalse(screen.elements.single { it.id == "below" }.visible)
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
        assertEquals(Frame(10.0, 20.0, 0.0, 0.0), screen.elements.single().frame.copy(width = 0.0, height = 0.0))
    }
}
