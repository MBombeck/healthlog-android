package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A check-up for ketones, which only the web app can create. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VorsorgeKetoneReminderTests {
    @get:Rule
    val words = AppWords()

    @Test
    fun `it has its name, a type nobody knows keeps the title of the person`() {
        val label = MeasurementReminderType.label("BLOOD_KETONES", fallback = "Mine")
        assertEquals(localized("reminder.type.bloodKetones"), label)
        assertNotEquals("Mine", label)
        assertEquals("Mine", MeasurementReminderType.label("SOME_FUTURE_TYPE", fallback = "Mine"))
    }

    @Test
    fun `the form does not offer it`() {
        assertTrue(MeasurementReminderType.catalog.none { it.wire == "BLOOD_KETONES" } && MeasurementReminderType.catalog.any { it.wire == "WEIGHT" })
    }

    @Test
    fun `it is ticked off, and its sheet draws the history`() {
        assertEquals(VorsorgeCard.PrimaryAction.MarkDone, VorsorgeCard.primaryAction(reminder("BLOOD_KETONES")))
        assertEquals(VorsorgeCard.DetailArm.Metric(MetricKind.bloodKetones), VorsorgeCard.detailArm(reminder("BLOOD_KETONES")))
    }
}
