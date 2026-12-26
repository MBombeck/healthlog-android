package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.OutboxKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What became of one captured reading, and that its row is the one the list shows. */
class CaptureEntryTests : StoreTest() {
    private fun store(status: Int): MeasurementsStore {
        server.answer = { if (status == 200) Answer.data("""{"id":"server-1","type":"WEIGHT","value":80,"unit":"kg","measuredAt":"2026-11-14T22:13:20Z","source":"MANUAL"}""") else Answer(status, """{"data":null,"error":"refused"}""") }
        return MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = UndoCoordinator())
    }

    private suspend fun MeasurementsStore.weigh() = captureEntry(MetricKind.weight, MeasurementValue.Scalar(80.0), note = null, recordedAt = Instant.parse("2026-11-14T22:13:20Z"))

    @Test
    fun `saved is the row of the server`() = onMain {
        val store = store(200)
        assertEquals("server-1", (store.weigh() as CapturedReading.Saved).measurement.id)
        assertEquals(listOf("server-1"), store.recent.map { it.id })
    }

    @Test
    fun `a reading that waits is captured once, and its deletion withdraws it`() = onMain {
        val store = store(503)
        val waiting = store.weigh() as CapturedReading.Queued
        assertEquals(store.recent, listOf(waiting.row))
        assertEquals(listOf(OutboxKind.createMeasurement), world.outbox.snapshot().map { it.kind })
        store.delete(waiting.measurement)
        assertTrue(store.recent.isEmpty())
        assertTrue(world.outbox.snapshot().isEmpty())
    }

    @Test
    fun `a refused one leaves nothing behind`() = onMain {
        val store = store(422)
        val refused = store.weigh()
        assertTrue(refused is CapturedReading.Failed)
        assertNull(refused.row)
        assertTrue(store.recent.isEmpty())
    }
}
