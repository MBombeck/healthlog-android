package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the cases of `MetricRangeDeltaPriorLabelTests`. */
class MetricRangeDeltaTests : ScreensTest() {
    private val reference = Instant.parse("2026-11-30T09:00:00Z")

    /** Two values a month ago and two of these days. */
    private fun own(before: Pair<Double, Double>, after: Pair<Double, Double>) = MetricRangeDelta.resolve(
        listOf(30 to before.first, 29 to before.second, 2 to after.first, 1 to after.second).map { (days, value) ->
            SeriesPoint(id = "$days", at = reference.addingTimeInterval(-days * 86_400.0), value = value)
        },
    )

    private fun server(delta: Double, unit: String = "kg", sentiment: TrendSentiment = TrendSentiment.neutral) =
        MetricRangeDelta.resolve(MetricRangeDelta.Source.Server(delta, unit, sentiment))

    @Test
    fun `too few points or a mean of zero give no line`() {
        assertNull(MetricRangeDelta.resolve(emptyList<SeriesPoint>()))
        assertNull(MetricRangeDelta.resolve(List(2) { SeriesPoint("$it", reference.addingTimeInterval(it * 86_400.0), 10.0) }))
        assertNull(own(-5.0 to 5.0, 4.0 to 6.0))
    }

    @Test
    fun `the comparison of the app is a share without a verdict`() {
        val rise = checkNotNull(own(100.0 to 100.0, 110.0 to 110.0))
        assertEquals(10.0, rise.percent)
        assertEquals("arrow.up", rise.symbol)
        assertTrue(rise.deltaText, rise.deltaText.startsWith("+10"))
        val fall = checkNotNull(own(80.0 to 80.0, 72.0 to 72.0))
        assertEquals("arrow.down", fall.symbol)
        assertTrue(fall.deltaText, fall.deltaText.startsWith("\u221210"))
        val flat = checkNotNull(own(50.0 to 50.0, 50.0 to 50.0))
        assertEquals("minus", flat.symbol)
        assertEquals(listOf(MetricRangeDelta.Sentiment.neutral), listOf(rise, fall, flat).map { it.sentiment }.distinct())
        assertEquals("Trend zum vorherigen Zeitraum", true, listOf(rise, fall, flat).all { it.comparesPriorWindow })
    }

    @Test
    fun `the change of the server stands in its unit, with its verdict`() {
        val change = checkNotNull(server(-0.6, sentiment = TrendSentiment.positive))
        assertEquals("\u22120,6 kg", change.deltaText)
        assertEquals("arrow.down", change.symbol)
        assertNull(change.percent)
        assertEquals(MetricRangeDelta.Sentiment.favourable, change.sentiment)
        assertEquals(MetricRangeDelta.Sentiment.adverse, server(4.0, "bpm", TrendSentiment.negative)?.sentiment)
        assertEquals(MetricRangeDelta.Sentiment.neutral, server(4.0, "bpm", TrendSentiment.unknown)?.sentiment)
        assertEquals("a change that reads as zero is one", "minus", server(0.01)?.symbol)
        assertNull(server(Double.NaN))
    }

    @Test
    fun `the line says what it compares with`() {
        val since = checkNotNull(server(1.0))
        val prior = checkNotNull(MetricRangeDelta.resolve(MetricRangeDelta.Source.PriorWindow(1.0, "kg", TrendIndicator.up)))
        val whole = ChartDetailRange.entries.map { MetricRangeDelta.suffix(prior, it) }
        assertEquals("one phrase for each period", ChartDetailRange.entries.size, whole.toSet().size)
        assertTrue(MetricRangeDelta.suffix(since, ChartDetailRange.month) !in whole)
    }

    @Test
    fun `the verdict is heard`() {
        val good = checkNotNull(server(-0.6, sentiment = TrendSentiment.positive))
        assertTrue(MetricRangeDelta.accessibilityText(good, "x").length > "${good.deltaText} x".length)
        assertEquals("+1 kg x", MetricRangeDelta.accessibilityText(checkNotNull(server(1.0)), "x"))
    }
}
