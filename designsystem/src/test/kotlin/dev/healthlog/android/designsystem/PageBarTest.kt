package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedElement
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** What the system draws on iOS around the words of the app: the symbols of a bar, and a row of a text and a symbol. */
class PageBarTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private fun CapturedScreen.element(id: String): CapturedElement = elements.single { it.id == id }

    @Test
    fun `the symbols of a pushed page stand on one surface and keep their size`() {
        val screen = capture("harness-page-bar") {
            HLNavigationPage(
                onBack = {},
                title = "Anfallskalender",
                actions = HLTabHeaderActions(HLTabHeaderAction.add("Neu", "add") {}, HLTabHeaderAction.more(identifier = "more") { Button("Bearbeiten") {} }),
            ) { HLPage { Text("Inhalt") } }
        }
        val back = screen.element("BackButton").frame
        val more = screen.element("more").frame
        val add = screen.element("add").frame
        for (frame in listOf(more, add)) assertEquals("at every text size", back.width to back.height, frame.width to frame.height)
        assertEquals("side by side, nothing between them", more.x + more.width, add.x, 0.4)
        assertEquals("the outermost ends at the margin of the page", 402 - 16.0, add.x + add.width, 0.4)
        val title = screen.texts.single { it.text == "Anfallskalender" }.frame
        assertTrue("the title stays clear of them: $title", title.x + title.width <= more.x)
    }

    @Test
    fun `a text that wraps ends with its longest line, so what stands behind it stays with its words`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val screen = capture("harness-wrapped-link") {
            Column(Modifier.width(170.dp).testTag("card"), horizontalAlignment = Alignment.CenterHorizontally) {
                HLTextLink("Quelle: Gemeinsamer Bundesausschuss", "https://example.org", Modifier.testTag("link"), Font.hlCaption)
                HLTextLink("Quelle", "https://example.org", Modifier.testTag("short"), Font.hlCaption)
            }
        }
        val card = screen.element("card").frame
        val link = screen.element("link").frame
        assertEquals(2, screen.texts.single { it.text.startsWith("Quelle: ") }.lines)
        assertTrue("$link in $card", link.width < card.width - 8)
        assertEquals("and stands in the middle", card.x + card.width / 2, link.x + link.width / 2, 0.7)
        assertTrue(screen.element("short").frame.width < link.width)
    }

    @Test
    fun `a value that has no room beside its label stands under it, and the label stays whole`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val screen = capture("harness-fact-row") {
            Column(Modifier.width(338.dp)) {
                HLFactRow("Anfallsart (ILAE 2025)", "Fokal mit eingeschränktem Bewusstsein, danach bilateral tonisch-klonisch")
                HLFactRow("Dauer", "6:07")
            }
        }
        fun text(start: String) = screen.texts.first { it.text.startsWith(start) }
        assertEquals(1, text("Anfallsart").lines)
        assertEquals(text("Anfallsart").frame.x, text("Fokal").frame.x, 0.4)
        assertTrue(text("Fokal").frame.y >= text("Anfallsart").frame.y + text("Anfallsart").frame.height)
        assertEquals("beside its label it ends at the edge", 338.0, text("6:07").frame.x + text("6:07").frame.width, 0.7)
    }
}
