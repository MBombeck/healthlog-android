package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.notifications.VorsorgeCard.DueBucket
import dev.healthlog.android.screens.notifications.VorsorgeCard.PrimaryAction
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the card of a check-up says and does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VorsorgeCardModelTests {
    @get:Rule
    val words = AppWords()

    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(day: String, time: String) = LocalDateTime.parse("2026-03-${day}T$time").atZone(berlin).toInstant()

    @Test
    fun `due goes by the days of the calendar, not by hours`() {
        val cases = listOf(
            Triple("10" to "12:00", "07" to "12:00", DueBucket.Overdue(3)),
            Triple("10" to "20:00", "10" to "09:00", DueBucket.Today),
            Triple("10" to "08:00", "10" to "10:00", DueBucket.Today),
            Triple("10" to "23:00", "11" to "01:00", DueBucket.Tomorrow),
            Triple("10" to "01:00", "09" to "23:00", DueBucket.Overdue(1)),
            Triple("10" to "08:00", "15" to "08:00", DueBucket.InDays(5)),
            // The clocks go forward between the two.
            Triple("28" to "12:00", "29" to "12:00", DueBucket.Tomorrow),
        )
        for ((now, due, bucket) in cases) {
            assertEquals("$now to $due", bucket, VorsorgeCard.dueBucket(at(due.first, due.second), at(now.first, now.second), Calendar(berlin)))
        }
        assertEquals(DueBucket.None, VorsorgeCard.dueBucket(null))
    }

    @Test
    fun `only today and overdue are due`() {
        assertTrue(DueBucket.Today.isDue && DueBucket.Overdue(1).isDue)
        assertFalse(DueBucket.Tomorrow.isDue || DueBucket.InDays(3).isDue || DueBucket.None.isDue)
    }

    @Test
    fun `a card measures, checks in or is ticked off`() {
        val measured = mapOf("WEIGHT" to MetricKind.weight, "BLOOD_PRESSURE_SYS" to MetricKind.bloodPressure, "WAIST_CIRCUMFERENCE" to MetricKind.waistCircumference)
        for ((type, kind) in measured) assertEquals(PrimaryAction.Measure(kind), VorsorgeCard.primaryAction(reminder(type)))
        for (type in listOf("PHQ9_SCORE", "GAD7_SCORE", "WHO5_SCORE", "SCI_SCORE")) assertEquals(type, PrimaryAction.CheckIn, VorsorgeCard.primaryAction(reminder(type)))
        for (type in listOf(null, "MUSCLE_MASS")) assertEquals(PrimaryAction.MarkDone, VorsorgeCard.primaryAction(reminder(type)))
    }

    @Test
    fun `the bars stand between a fifth and the whole height`() {
        assertNull(VorsorgeCard.stripHeights(listOf(70.0)))
        val heights = checkNotNull(VorsorgeCard.stripHeights(listOf(60.0, 70.0, 80.0)))
        assertEquals(listOf(0.18, 0.59, 1.0), heights.map { Math.round(it * 100) / 100.0 })
        assertEquals("equal values are no division by zero", listOf(0.18, 0.18), VorsorgeCard.stripHeights(listOf(72.0, 72.0)))
    }

    @Test
    fun `the rhythm is said in days, a rule as one's own`() {
        assertEquals(localized("vorsorge.card.cadence.everyNDays", 30), VorsorgeCard.cadenceText(reminder()))
        assertEquals(localized("vorsorge.card.cadence.custom"), VorsorgeCard.cadenceText(reminder(intervalDays = null, rrule = "FREQ=MONTHLY")))
        assertNull(VorsorgeCard.cadenceText(reminder(intervalDays = null)))
    }

    @Test
    fun `the coach stores a key as the name, a person their own words`() {
        val coach = MeasurementReminderRow.Origin.coach
        val key = "coach.reminderSuggestion.cadence.bp722"
        assertNotEquals(key, VorsorgeCard.resolvedLabel(reminder(label = key, origin = coach)))
        assertEquals("$key.later", VorsorgeCard.resolvedLabel(reminder(label = "$key.later", origin = coach)))
        assertEquals("Blood pressure", VorsorgeCard.resolvedLabel(reminder(label = "  Blood pressure ")))
        assertNull(VorsorgeCard.resolvedLabel(reminder(label = "   ")))
    }

    @Test
    fun `without an answer the bars of the same type stay, never those of another`() = runTest {
        val first = VorsorgeTrend.read("WEIGHT", holding = null) { listOf(60.0, 70.0, 80.0) }
        assertTrue(first.arrived && first.trend?.heights?.size == 3)
        val offline = VorsorgeTrend.read("WEIGHT", holding = first.trend) { throw HLError.Offline }
        assertEquals(first.trend to false, offline.trend to offline.arrived)
        assertNull(VorsorgeTrend.read("PULSE", holding = first.trend) { throw HLError.Offline }.trend)
        val emptied = VorsorgeTrend.read("WEIGHT", holding = first.trend) { listOf(80.0) }
        assertTrue(emptied.trend == null && emptied.arrived)
    }

    @Test
    fun `an empty page explains nothing`() {
        assertTrue(VorsorgeCard.shouldShowEmptyState(emptyList()) && !VorsorgeCard.showsSources(emptyList()))
        assertTrue(VorsorgeCard.showsSources(listOf(reminder())))
    }
}
