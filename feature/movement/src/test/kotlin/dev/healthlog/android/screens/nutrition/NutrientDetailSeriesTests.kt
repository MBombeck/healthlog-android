package dev.healthlog.android.screens.nutrition

import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDayPointDTO
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.NutrientPersonalTarget
import dev.healthlog.android.models.NutrientReferenceDTO
import dev.healthlog.android.models.NutrientReferenceDirection
import dev.healthlog.android.models.NutrientReferenceKind
import dev.healthlog.android.models.NutrientTargetDirection
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.isSyncable
import dev.healthlog.android.models.serverCases
import dev.healthlog.android.screens.RuleTest
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first suite of `EP2C2NutritionRecordsTests.swift`, the targets of `Server148AppSideTests.swift` and the target of `EntryKeepsStoredNumberTests.swift`. */
class NutrientDetailSeriesTests : RuleTest(Locale.GERMANY) {
    private fun days(vararg days: Pair<String, Double>) = days.map { NutrientDayPointDTO(day = it.first, amount = it.second) }
    private val days = days("2026-11-10" to 12.0, "2026-11-11" to 0.0, "2026-11-12" to 4.0, "2026-11-13" to 0.0, "2026-11-14" to 8.0)

    /** From `NutrientBatchDTOTests.swift`: these come only from Health Connect or an access token. */
    @Test
    fun `a nutrient that is only read has a name`() {
        for (code in NutrientCode.serverCases.filter { !it.isSyncable }) {
            val name = NutrientDisplay.name(code)
            assertFalse(code.rawValue, name == code.rawValue || name.startsWith("nutrients.names."))
        }
    }

    @Test
    fun `the history has the days with a value, the newest first`() =
        assertEquals(listOf("2026-11-14", "2026-11-12", "2026-11-10"), NutrientDetailSeries.history(days).map { it.id })

    @Test
    fun `the bars run from the oldest day, and are read at noon`() {
        val bars = NutrientDetailSeries.chartDays(days)
        assertEquals(listOf(12.0, 4.0, 8.0), bars.map { it.amount })
        val berlin = ZoneId.of("Europe/Berlin")
        assertEquals("2026-11-10T00:00", bars.first().day.atZone(berlin).toLocalDateTime().toString())
        assertEquals("2026-11-10T12:00", bars.first().midday.atZone(berlin).toLocalDateTime().toString())
    }

    @Test
    fun `the figures count the days with a value only`() {
        assertEquals(NutrientDetailSeries.Stats(min = 4.0, mean = 8.0, max = 12.0, median = 8.0), NutrientDetailSeries.stats(days))
        assertEquals(4.0, NutrientDetailSeries.stats(days("2026-11-01" to 2.0, "2026-11-02" to 6.0))?.median)
        assertNull(NutrientDetailSeries.stats(days("2026-11-01" to 0.0)))
        assertTrue(NutrientDetailSeries.history(days("2026-11-01" to 0.0)).isEmpty())
    }

    @Test
    fun `a day nobody can read is left out`() {
        assertNull(NutrientDetailSeries.date(fromDayKey = "gestern"))
        assertTrue(NutrientDetailSeries.chartDays(days("gestern" to 3.0)).isEmpty())
    }

    @Test
    fun `a small amount keeps two decimals`() {
        assertEquals(0..2, NutrientDetailSeries.fractionDigits(1.25))
        assertEquals(0..0, NutrientDetailSeries.fractionDigits(88.0))
        assertEquals(0..0, NutrientDetailSeries.fractionDigits(12.5))
    }

    @Test
    fun `the line of the chart is the own target before the reference`() {
        val reference = NutrientReferenceDTO(kind = NutrientReferenceKind.pri, direction = NutrientReferenceDirection.target, value = 57.0, source = "EFSA")
        assertEquals(NutrientTargetPresentation.ChartLine(lower = 57.0, upper = null), NutrientTargetPresentation.chartLine(null, reference))
        assertEquals(NutrientTargetPresentation.ChartLine(lower = null, upper = 2000.0), NutrientTargetPresentation.chartLine(NutrientPersonalTarget(2000.0, NutrientTargetDirection.limit), reference))
        assertNull(NutrientTargetPresentation.chartLine(null, null))
    }

    @Test
    fun `an own target is an amount above zero, and what was stored comes back as it was`() {
        fun value(text: String) = NutrientTargetEditorSheet.target(NutrientTargetDirection.limit, text)?.value
        assertEquals(2.5, value("2,5"))
        for (text in listOf("0", "", "-5", "viel")) assertNull(text, value(text))
        for (number in listOf(0.1, 2.5, 72.35, 1234.567, 100000.0)) assertEquals(number, value(RecordedNumber.entryText(number)))
    }

    @Test
    fun `targets are offered once the server keeps them`() {
        assertFalse(NutrientTargetPresentation.offersTargets(supported = false, known = null))
        assertTrue(NutrientTargetPresentation.offersTargets(supported = true, known = null))
        assertTrue(NutrientTargetPresentation.offersTargets(supported = false, known = NutrientPersonalTarget(1.0, NutrientTargetDirection.target)))
    }

    @Test
    fun `the reference says which way it points and what kind it is`() {
        val upper = NutrientDetailScreen.referenceHeadline(NutrientReferenceDTO(NutrientReferenceKind.safeLevel, NutrientReferenceDirection.upperGuidance, 2000.0, "EFSA"))
        val target = NutrientDetailScreen.referenceHeadline(NutrientReferenceDTO(NutrientReferenceKind.pri, NutrientReferenceDirection.target, 57.0, "EFSA"))
        val unnamed = NutrientDetailScreen.referenceHeadline(NutrientReferenceDTO(NutrientReferenceKind.unknown, NutrientReferenceDirection.target, 57.0, "EFSA"))
        assertEquals(3, setOf(upper, target, unnamed).size)
        assertTrue(target, target.startsWith(unnamed) && target.endsWith(")"))
        assertFalse(unnamed, "(" in unnamed)
    }
}
