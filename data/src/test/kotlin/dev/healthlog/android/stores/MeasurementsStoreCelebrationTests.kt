package dev.healthlog.android.stores

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.PersonalRecordDTO.Direction
import dev.healthlog.android.models.TimeBucket
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** From `MeasurementsStoreCelebrationTests.swift`. */
class MeasurementsStoreCelebrationTests {
    private val now = Instant.ofEpochSecond(1_716_854_400)

    private fun record(id: String, type: String, value: Double, direction: Direction = Direction.max) = PersonalRecordDTO(id, "u1", type, null, direction, value, "", now, null, "TEST", null, now)
        .let { PersonalRecord(id, it, kind = null, sparklineValues = emptyList(), peakIndex = null, previousValue = null, buckets = setOf(TimeBucket.allTime), impressiveness = 0.8) }

    private fun event(kind: MetricKind, value: Double, vararg records: PersonalRecord) =
        MeasurementsStore.makeCelebrationEvent(Measurement(id = "local-1", kind = kind, recordedAt = now, value = MeasurementValue.Scalar(value)), records.toList(), now)

    @Test
    fun `a value over the best is a record and names the one before`() {
        val event = checkNotNull(event(MetricKind.steps, 22500.0, record("p1", "ACTIVITY_STEPS", 18000.0)))
        assertEquals("ACTIVITY_STEPS", event.base.metricType)
        assertEquals(22500.0, event.base.value, 0.0)
        assertEquals(18000.0, event.previousValue)
        assertEquals(MetricKind.steps, event.kind)
        assertNotNull(event(MetricKind.steps, 22500.0, record("p1", "activity_steps", 18000.0)))
    }

    @Test
    fun `as good as the best, below it and the very first are none`() {
        assertNull(event(MetricKind.weight, 80.0, record("p1", "WEIGHT", 80.0)))
        assertNull(event(MetricKind.steps, 22500.0, record("p1", "ACTIVITY_STEPS", 25000.0)))
        assertNull(event(MetricKind.weight, 80.0))
    }

    @Test
    fun `the best of several counts`() {
        val records = arrayOf(record("p1", "ACTIVITY_STEPS", 12000.0), record("p2", "ACTIVITY_STEPS", 22000.0))
        assertNull(event(MetricKind.steps, 21000.0, *records))
        assertEquals(22000.0, event(MetricKind.steps, 23000.0, *records)?.previousValue)
    }

    @Test
    fun `where lower is better only a new low is one`() {
        val records = listOf(85.0, 82.0, 80.0).mapIndexed { index, value -> record("w$index", "WEIGHT", value, Direction.min) }.toTypedArray()
        assertNull(event(MetricKind.weight, 86.0, *records))
        val low = checkNotNull(event(MetricKind.weight, 79.0, *records))
        assertEquals(80.0, low.previousValue)
        assertEquals(Direction.min, low.base.direction)
        assertNull(event(MetricKind.weight, 90.0, record("p1", "WEIGHT", 80.0, Direction.unknown)))
    }

    @Test
    fun `a blood pressure is none, its two values are compared by the server`() {
        val pressure = Measurement(id = "bp", kind = MetricKind.bloodPressure, recordedAt = now, value = MeasurementValue.BloodPressure(systolic = 140.0, diastolic = 90.0))
        assertNull(MeasurementsStore.makeCelebrationEvent(pressure, listOf(record("p1", "BLOOD_PRESSURE_SYS", 130.0)), now))
    }

    @Test
    fun `the kinds the server keeps records of have its word`() {
        val words = mapOf(
            MetricKind.weight to "WEIGHT", MetricKind.steps to "ACTIVITY_STEPS", MetricKind.pulse to "PULSE", MetricKind.sleep to "SLEEP_DURATION", MetricKind.glucose to "BLOOD_GLUCOSE",
            MetricKind.restingHeartRate to "RESTING_HEART_RATE", MetricKind.vo2Max to "VO2_MAX", MetricKind.hrv to "HEART_RATE_VARIABILITY",
            MetricKind.bloodPressure to null, MetricKind.walkingSpeed to null, MetricKind.bmi to null,
        )
        for ((kind, word) in words) assertEquals(kind.name, word, MeasurementsStore.personalRecordMetricType(kind))
    }
}
