package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.toCreateDTOs
import dev.healthlog.android.repositories.MeasurementsRepository
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A reading entered later keeps the time it was taken at. */
class MeasurementBackdatingTests : StoreTest() {
    private val then = Instant.parse("2026-11-20T06:30:00Z")

    @Test
    fun `it stands at its place in the list, not at the top`() = onMain {
        server.answer = { Answer(503) }
        val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = UndoCoordinator())
        fun row(id: String, at: String) = Measurement(id, MetricKind.weight, Instant.parse(at), MeasurementValue.Scalar(80.0))
        store.recent = listOf(row("late", "2026-11-25T06:30:00Z"), row("early", "2026-11-10T06:30:00Z"))
        store.captureEntry(MetricKind.weight, MeasurementValue.Scalar(79.0), note = null, recordedAt = then)
        assertEquals(listOf(80.0, 79.0, 80.0), store.recent.map { (it.value as MeasurementValue.Scalar).value })
        assertEquals(then, store.recent[1].recordedAt)
        val waiting = world.outbox.snapshot().single().payload.utf8()
        assertTrue(waiting, "2026-11-20T06:30:00" in waiting)
    }

    @Test
    fun `both halves of a blood pressure go out with the same time`() {
        val halves = Measurement("a", MetricKind.bloodPressure, then, MeasurementValue.BloodPressure(121.0, 79.0)).toCreateDTOs()
        assertEquals(2, halves.size)
        assertEquals(1, halves.map { it.measuredAt }.toSet().size)
    }
}
