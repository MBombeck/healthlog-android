package dev.healthlog.android.designsystem

import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Inter takes the room of San Francisco. Over the texts of the app every size
 * and weight is within one percent, so a page breaks its lines where iOS does.
 * One word alone may differ more, its letters are others.
 */
class TextWidthVectorTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private class Row(val size: Int, val weight: Font.Weight, val text: String, val expected: Double, val digits: Boolean) {
        var width = 0.0
    }

    @Test
    fun `texts are as wide as on iOS`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val rows = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "texts.json").readText()).jsonArray.map {
            val row: JsonObject = it.jsonObject
            fun value(key: String) = row.getValue(key).jsonPrimitive
            Row(value("size").int, Font.Weight.valueOf(value("weight").content), value("text").content, value("width").double, digits = "digits" in row)
        }
        capture("harness-text-widths") {
            val measurer = rememberTextMeasurer(cacheSize = 0)
            for (row in rows) {
                val font = Font.system(row.size.dp, row.weight).let { if (row.digits) it.monospacedDigit() else it }
                row.width = measurer.measure(row.text, font.textStyle(), maxLines = 1).multiParagraph.maxIntrinsicWidth / 3.0
            }
            Text("${rows.size} texts")
        }
        val shares = rows.groupBy { Triple(it.size, it.weight, it.digits) }.mapValues { (_, texts) -> texts.sumOf { it.width } / texts.sumOf { it.expected } - 1 }
        // Eleven values with equal digits are fewer letters to even out.
        val off = shares.filter { (font, share) -> abs(share) > if (font.third) 0.015 else 0.01 }.keys.toList()
        assertEquals(shares.entries.joinToString("\n") { (font, share) -> "$font: ${"%.2f".format(share * 100)} %" }, emptyList<Triple<Int, Font.Weight, Boolean>>(), off)
        val single = rows.filter { abs(it.width / it.expected - 1) > 0.05 && abs(it.width - it.expected) > 1.0 }
            .map { "${it.size} ${it.weight} '${it.text}': iOS ${it.expected}, here ${"%.1f".format(it.width)}" }
        assertEquals(single.joinToString("\n"), emptyList<String>(), single)
    }
}
