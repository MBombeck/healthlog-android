package dev.healthlog.android.designsystem

import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HLReadingHeroTests {
    private val berlin = Calendar(ZoneId.of("Europe/Berlin"))
    private val language = Locale.getDefault()

    @Before
    fun setUp() {
        LocaleFormats.current = IcuFormats
        Locale.setDefault(Locale.GERMANY)
    }

    @After
    fun tearDown() = Locale.setDefault(language)

    /** Settings of their own, so no test reads or changes another's choice. */
    private fun defaults(time: HLTimeFormat, date: HLDateFormat = HLDateFormat.auto) = InMemoryUserDefaults().apply {
        set(time.rawValue, forKey = HLTimeFormat.defaultsKey)
        set(date.rawValue, forKey = HLDateFormat.defaultsKey)
    }

    private fun text(date: String, now: String = date, hasTime: Boolean = true, time: HLTimeFormat = HLTimeFormat.twentyFourHour, order: HLDateFormat = HLDateFormat.auto) =
        HLReadingHeroStyle.dateText(Instant.parse(date), hasTime, Instant.parse(now), berlin, defaults(time, order))

    @Test
    fun `number, unit and date take the roles of the reference page`() =
        assertEquals(listOf(HLTextRole.heroValue, HLTextRole.valueUnit, HLTextRole.rowSubtitle), listOf(HLReadingHeroStyle.numberRole, HLReadingHeroStyle.unitRole, HLReadingHeroStyle.dateRole))

    @Test
    fun `the date line follows the chosen clock and the language`() {
        val afternoon = "2026-11-30T13:05:00Z"
        assertTrue(text(afternoon), text(afternoon).contains("14:05"))
        val twelve = text(afternoon, time = HLTimeFormat.twelveHour)
        assertTrue(twelve, twelve.contains("2:05") && !twelve.contains("14"))
        for (order in HLDateFormat.entries) assertEquals("a month in words stays German, $order", text(afternoon), text(afternoon, order = order))
    }

    @Test
    fun `a value of a whole day has a weekday and no time`() {
        val line = text("2026-12-22T00:00:00Z", now = "2026-12-23T00:00:00Z", hasTime = false)
        assertTrue(line, line.startsWith("Dienstag") && line.contains("22"))
        assertFalse(line, line.contains(":") || line.contains("2026"))
    }

    @Test
    fun `a reading of this year keeps its day, one of another year names it`() {
        assertFalse(text("2026-03-04T07:00:00Z", now = "2026-12-23T11:00:00Z").contains("2026"))
        assertTrue(text("2024-03-04T07:00:00Z", now = "2026-12-23T11:00:00Z").contains("2024"))
        // Berlin is in the new year already.
        assertFalse(text("2026-12-31T23:30:00Z", now = "2027-01-02T11:00:00Z").contains("2027"))
    }

    @Test
    fun `number and unit are read in one go`() {
        assertEquals("+120 kcal", HLReadingHeroStyle.spoken("+120", "kcal"))
        assertEquals(listOf("7 h", "7 h"), listOf(null, "").map { HLReadingHeroStyle.spoken("7 h", it) })
        assertNull(HLReadingHeroStyle.spoken(null, "mg"))
    }
}
// LabReadingHero, CustomMetricDetailScreen, NutrientDetailScreen, EnergyBalanceFormat: with their pages
