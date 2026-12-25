package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Steps as the server counts them: a day once, from one source, and no day that nothing was counted on. */
class SeriesDayTotalTests {
    private val now = Instant.parse("2026-11-30T09:00:00Z")

    @Before fun hold() = HLClock.hold(now, ZoneId.of("Europe/Berlin"))

    @After fun release() = HLClock.release()

    private fun series(kind: String, totals: String) = hlJson.decodeFromString<MeasurementSeries>(
        """{"kind":"$kind","points":[{"id":"a","at":"2026-11-29T08:00:00Z","value":100}],"stats":{"mean":100,"min":100,"max":100,"stdDev":0,"count":1}$totals}""",
    )

    private val days = ""","dayTotals":[{"day":"2026-11-27","value":6000,"source":"GARMIN"},{"day":"2026-11-30","value":2000,"source":"APPLE_HEALTH"}]"""

    @Test
    fun `each day is one point at its noon, today at the latest now, and the figures go with it`() {
        val steps = series("steps", days)
        assertEquals(listOf("day:2026-11-27", "day:2026-11-30"), steps.points.map { it.id })
        assertEquals(listOf(Instant.parse("2026-11-27T11:00:00Z"), now), steps.points.map { it.at })
        assertEquals(SeriesStats(mean = 4000.0, min = 2000.0, max = 6000.0, stdDev = 2000.0, count = 2), steps.stats)
    }

    @Test
    fun `another kind, an older server or a shape nobody knows leave the points as they are`() {
        for (series in listOf(series("weight", days), series("steps", ""), series("steps", ""","dayTotals":"soon""""))) {
            assertEquals(listOf("a"), series.points.map { it.id })
            assertNull(series.dayTotals)
            assertEquals(1, series.stats.count)
        }
        assertEquals("a period without a step is empty, not zero", 0, series("steps", ""","dayTotals":[]""").points.size)
    }
}
