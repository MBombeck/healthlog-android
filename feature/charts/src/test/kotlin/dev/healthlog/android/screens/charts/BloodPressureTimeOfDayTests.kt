package dev.healthlog.android.screens.charts

import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BloodPressureTimeOfDayTests {
    private val locale = Locale.getDefault()
    private val formats = LocaleFormats.current

    @Before
    fun german() {
        Locale.setDefault(Locale.GERMANY)
        LocaleFormats.current = IcuFormats
    }

    @After
    fun back() {
        Locale.setDefault(locale)
        LocaleFormats.current = formats
    }

    private val morning = BloodPressureTimeOfDay.PartSummary(
        BloodPressureTimeOfDay.Part.morning, startHour = 4, endHour = 12, readingCount = 11, systolic = 134, diastolic = 86, pulseReadingCount = 11, pulse = 66,
    )
    private val midday = morning.copy(part = BloodPressureTimeOfDay.Part.midday, startHour = 12, endHour = 18, readingCount = 2, systolic = null, diastolic = null, pulse = null)
    private val evening = morning.copy(part = BloodPressureTimeOfDay.Part.evening, startHour = 18, endHour = 4)

    private fun summary(readingCount: Int = 24, days: Int = 30) =
        BloodPressureTimeOfDay(days, "Europe/Berlin", minReadings = 3, readingCount = readingCount, parts = listOf(morning, midday, evening), morningEveningDifference = null)

    @Test
    fun `the section needs a server known to have the route, and the blood pressure page`() {
        fun available(version: String?, kind: MetricKind = MetricKind.bloodPressure) = BloodPressureTimeOfDaySection.isAvailable(kind, version)
        assertFalse(available(null))
        assertFalse(available("1.46.9"))
        assertTrue(available("1.47.0"))
        assertTrue(available("1.48.2"))
        assertFalse(available("1.48.2", MetricKind.pulse))
        assertFalse(available("1.48.2", MetricKind.weight))
    }

    @Test
    fun `a new range is read, one read before is there at once`() = runBlocking {
        val asked = mutableListOf<Int>()
        val model = BloodPressureTimeOfDayModel { days ->
            asked += days
            summary(readingCount = days, days = days)
        }
        assertEquals(BloodPressureTimeOfDayModel.Phase.Loading, model.phase)
        model.load(30)
        assertEquals(BloodPressureTimeOfDayModel.Phase.Loaded(summary(30, 30)), model.phase)
        assertEquals(30, model.shownDays)
        model.load(7)
        assertEquals(BloodPressureTimeOfDayModel.Phase.Loaded(summary(7, 7)), model.phase)
        assertEquals(7, model.shownDays)
        assertFalse(model.isRefreshing)
        model.load(30)
        assertEquals(listOf(30, 7, 30), asked)
        assertEquals(30, model.shownDays)
    }

    @Test
    fun `a refusal is the disabled card, a broken line the retry, and a held answer survives`() = runBlocking {
        suspend fun phase(error: HLError) = BloodPressureTimeOfDayModel { throw error }.apply { load(30) }.phase
        assertEquals(BloodPressureTimeOfDayModel.Phase.Disabled(null), phase(HLError.Server(403, "sharing.client.access.denied", "")))
        assertEquals(BloodPressureTimeOfDayModel.Phase.Disabled(null), phase(HLError.ModuleDisabled("measurements")))
        assertEquals(BloodPressureTimeOfDayModel.Phase.Absent, phase(HLError.Server(404, null, "")))
        assertEquals(BloodPressureTimeOfDayModel.Phase.Failed, phase(HLError.Offline))
        // Left to the next read.
        assertEquals(BloodPressureTimeOfDayModel.Phase.Loading, phase(HLError.Canceled))

        var fails = false
        val flaky = BloodPressureTimeOfDayModel { days -> if (fails) throw HLError.Server(500, null, "") else summary(days = days) }
        flaky.load(30)
        fails = true
        flaky.load(30)
        assertEquals(BloodPressureTimeOfDayModel.Phase.Loaded(summary(days = 30)), flaky.phase)
        // A range never read has nothing to hold.
        flaky.load(7)
        assertEquals(BloodPressureTimeOfDayModel.Phase.Failed, flaky.phase)
        fails = false
        flaky.load(7)
        assertEquals(BloodPressureTimeOfDayModel.Phase.Loaded(summary(days = 7)), flaky.phase)
    }

    @Test
    fun `the hours are the server's, and the evening runs past midnight`() {
        val defaults = InMemoryUserDefaults()
        val first = BloodPressureTimeOfDaySection.hours(morning, defaults)
        assertTrue(first, "04:00" in first && "11:59" in first)
        val last = BloodPressureTimeOfDaySection.hours(evening, defaults)
        assertTrue(last, "18:00" in last && "03:59" in last)
    }

    @Test
    fun `the figures are the server's, kilopascals only convert`() {
        val mmHg = UnitPreferences.standard
        assertEquals("134/86", BloodPressureTimeOfDaySection.pair(morning, mmHg))
        assertNull(BloodPressureTimeOfDaySection.pair(midday, mmHg))
        assertEquals("+6", BloodPressureTimeOfDaySection.signed(6, mmHg))
        assertEquals("0", BloodPressureTimeOfDaySection.signed(0, mmHg))
        assertEquals("-4", BloodPressureTimeOfDaySection.signed(-4, mmHg))
        assertEquals("17,9/11,5", BloodPressureTimeOfDaySection.pair(morning, mmHg.copy(bloodPressure = BloodPressureUnit.kPa)))
    }

    @Test
    fun `every figure of a part is spoken`() {
        assertNotEquals(BloodPressureTimeOfDaySection.readings(1), BloodPressureTimeOfDaySection.readings(2))
        val first = BloodPressureTimeOfDaySection.spokenValue(morning, UnitPreferences.standard)
        assertTrue(first, listOf("134", "86", "11", "66").all { it in first })
        val second = BloodPressureTimeOfDaySection.spokenValue(midday, UnitPreferences.standard)
        assertTrue(second, localized("insights.bpTimeOfDay.notEnough") in second && "2" in second)
    }
}
