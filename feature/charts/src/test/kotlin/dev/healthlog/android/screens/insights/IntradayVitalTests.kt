package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.insights.sub.IntradayPulseBlock
import dev.healthlog.android.screens.insights.sub.IntradayVitalBlock
import dev.healthlog.android.stores.IntradayVitalStore
import dev.healthlog.android.util.InMemoryUserDefaults
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wire and the store of the day have their tests in the data module. With the days of `IntradayPulseMathTests`. */
class IntradayVitalTests {
    private fun keys(vararg names: String): String? {
        val defaults = InMemoryUserDefaults()
        ServerFeatureKeys.record(names.toList(), defaults)
        return ServerFeatureKeys.storedValue(defaults)
    }

    @Test
    fun `the block of the day needs the key of the server, on two pages only`() {
        val older = keys("insights.chart-context", "daily.morning")
        val today = keys("insights.chart-context", "insights.vital-intraday")
        for (kind in listOf(MetricKind.spo2, MetricKind.hrv)) {
            assertNull(IntradayVitalBlock.kind(kind, featureKeys = null))
            assertNull(IntradayVitalBlock.kind(kind, featureKeys = older))
            assertEquals(kind, IntradayVitalBlock.kind(kind, featureKeys = today)?.metric)
        }
        assertNull(IntradayVitalBlock.kind(MetricKind.pulse, featureKeys = today))
        assertNull(IntradayVitalBlock.kind(MetricKind.weight, featureKeys = today))
        assertTrue(IntradayPulseBlock.isAvailable(MetricKind.pulse))
        assertFalse(IntradayPulseBlock.isAvailable(MetricKind.spo2))
    }

    @Test
    fun `the variability names its measure, the oxygen has none to name`() {
        val keys = IntradayVitalDTO.HRVStatistic.entries.map { IntradayVitalBlock.statisticKey(it) }
        assertEquals(keys.size, keys.filterNotNull().toSet().size)
        assertNull(IntradayVitalBlock.statisticKey(null))
    }

    @Test
    fun `only the day it opens on hides the card when it is empty`() {
        fun hides(day: IntradayVitalDTO?, hasSettled: Boolean = true, loadFailed: Boolean = false, hasStepped: Boolean = false) =
            IntradayVitalStore.hidesCard(day, hasSettled, loadFailed, hasStepped)
        val empty = IntradayVitalDTO("2026-12-05", "Europe/Berlin", "hrv", null, null, "ms", 10, "tenMin", emptyList())
        assertTrue(hides(empty))
        assertTrue("the server refused", hides(null))
        assertFalse(hides(empty, hasStepped = true))
        assertFalse(hides(null, loadFailed = true))
        assertFalse(hides(null, hasSettled = false))
    }

    @Test
    fun `a day is one of the profile, and the steps are whole days across a clock change`() {
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals("2026-07-25", IntradayDays.dayKey(berlin, now = Instant.parse("2026-07-24T23:30:00Z")))
        assertEquals("2026-03-30", IntradayDays.shift("2026-03-29", by = 1))
        assertEquals("2026-03-28", IntradayDays.shift("2026-03-29", by = -1))
        assertEquals("2026-10-26", IntradayDays.shift("2026-10-25", by = 1))
        assertNull(IntradayDays.shift("nonsense", by = -1))
    }

    @Test
    fun `there is no way past today`() {
        assertEquals("2026-07-24", IntradayDays.nextDayKey(after = "2026-07-23", todayKey = "2026-07-24"))
        assertNull(IntradayDays.nextDayKey(after = "2026-07-24", todayKey = "2026-07-24"))
    }
}
