package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.screens.notifications.VorsorgeCard.DetailArm
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the sheet of a check-up draws. */
class VorsorgeDetailArmTests {
    private fun reading(id: String, second: Long, value: MeasurementValue) =
        Measurement(id = id, kind = MetricKind.weight, recordedAt = Instant.ofEpochSecond(second), value = value)

    @Test
    fun `a questionnaire comes first, then a metric that can be entered, else the text`() {
        val arms = mapOf(
            "PHQ9_SCORE" to DetailArm.Screening(MentalHealthInstrument.phq9), "GAD7_SCORE" to DetailArm.Screening(MentalHealthInstrument.gad7),
            "WHO5_SCORE" to DetailArm.Screening(MentalHealthInstrument.who5), "SCI_SCORE" to DetailArm.Screening(MentalHealthInstrument.sci),
            "WEIGHT" to DetailArm.Metric(MetricKind.weight), "BLOOD_PRESSURE_SYS" to DetailArm.Metric(MetricKind.bloodPressure),
            "MUSCLE_MASS" to DetailArm.FreeText, "SOME_FUTURE_TYPE" to DetailArm.FreeText, null to DetailArm.FreeText,
        )
        for ((type, arm) in arms) assertEquals("$type", arm, VorsorgeCard.detailArm(reminder(type)))
    }

    @Test
    fun `the points run from the oldest to the newest, one is no line`() {
        val rows = listOf(reading("c", 300, MeasurementValue.Scalar(12.0)), reading("b", 200, MeasurementValue.Scalar(11.0)), reading("a", 100, MeasurementValue.Scalar(10.0)))
        assertEquals(listOf("a" to 10.0, "b" to 11.0, "c" to 12.0), VorsorgeCard.chartPoints(rows)?.map { it.id to it.value })
        assertNull(VorsorgeCard.chartPoints(rows.take(1)))
    }

    @Test
    fun `blood pressure is drawn by its upper value`() {
        val rows = listOf(reading("2", 200, MeasurementValue.BloodPressure(128.0, 82.0)), reading("1", 100, MeasurementValue.BloodPressure(120.0, 80.0)))
        assertEquals(listOf(120.0, 128.0), VorsorgeCard.chartPoints(rows)?.map { it.value })
    }
}
