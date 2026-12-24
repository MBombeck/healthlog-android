package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A long German word breaks behind its hyphen, as on iOS, and not in the middle of its last part. */
class HyphenBreakTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val word = "Zwei-Faktor-Authentifizierung"

    @Test
    fun `a word breaks behind its hyphen and is still read as it is written`() {
        assumeTrue(variant == CaptureVariant.germanLargestFont)
        var layout: TextLayoutResult? = null
        drive({ Text(word, Modifier.width(300.dp), Font.hlSubhead.weight(Font.Weight.medium), onTextLayout = { layout = it }) }) {
            waitForIdle()
            onAllNodesWithText(word).assertCountEquals(1)
            assertNotNull(layout)
            val result = layout!!
            val first = result.layoutInput.text.text.substring(0, result.getLineEnd(0))
            assertEquals("Zwei-Faktor-", first.replace("\u200B", ""))
            assertEquals(2, result.lineCount)
        }
    }

    @Test
    fun `only a hyphen between two letters is one`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        for (text in listOf("2026-12-19", "Apache-2.0", "-5", "Ein Satz - mit Strich", "ohne")) {
            val plain = AnnotatedString(text)
            assertSame(text, plain, plain.breakingAfterHyphens())
        }
        assertEquals("E-\u200BMail und QR-\u200BCode", AnnotatedString("E-Mail und QR-Code").breakingAfterHyphens().text)
    }

    @Test
    fun `the styles of a text stay on their words`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val text = buildAnnotatedString {
            append("E-Mail ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("QR-Code") }
        }.breakingAfterHyphens()
        assertEquals(listOf("QR-\u200B", "Code"), text.spanStyles.map { text.text.substring(it.start, it.end) }.map { if (it == "QR-") "QR-\u200B" else it })
    }
}
