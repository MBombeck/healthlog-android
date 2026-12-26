package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ReadingOrigin
import dev.healthlog.android.models.SleepNightSplit
import dev.healthlog.android.repositories.MeasurementsRepository
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists read anew when a write has settled, never on the change that shows at once: a read before the server knew of it brought a deleted reading back. */
class MeasurementsStoreSettledWritesTests : StoreTest() {
    private val row = Measurement(
        "m1", MetricKind.weight, Instant.ofEpochSecond(1_700_000_000), MeasurementValue.Scalar(72.4), "before", MeasurementSource.appleHealth, "hk-4",
        sleepSplit = SleepNightSplit(mainAsleepMinutes = 400.0, napCount = 1, napAsleepMinutes = 30.0),
        timeZone = "Asia/Kolkata",
        origin = ReadingOrigin.of(MeasurementSource.appleHealth, "Watch7,1", "AUTOMATIC"),
    )

    private fun store(answer: Answer) = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = UndoCoordinator()).also {
        server.answer = { answer }
        it.recent = listOf(row)
    }

    @Test
    fun `the row that disappears at once does not count, the deletion on the server does`() = onMain {
        val goesOn = CountDownLatch(1)
        val store = store(Answer(200, "{}"))
        server.answer = {
            goesOn.await(20, TimeUnit.SECONDS)
            Answer(200, "{}")
        }
        val before = store.settledWrites
        val deletion = async { store.delete(row) }
        while (server.asked.isEmpty()) delay(5)
        assertTrue(store.recent.isEmpty())
        assertEquals("a read now would still find it", before, store.settledWrites)
        goesOn.countDown()
        assertTrue(deletion.await())
        assertEquals(before + 1, store.settledWrites)
    }

    @Test
    fun `a deletion that waits stays, a refused one comes back, and neither settles`() = onMain {
        for ((status, left) in listOf(503 to 0, 404 to 1)) {
            val store = store(if (status == 404) Answer(404, """{"data":null,"error":"not found"}""") else Answer(status))
            val before = store.settledWrites
            assertFalse(store.delete(row))
            assertEquals("status $status", left, store.recent.size)
            assertEquals(before, store.settledWrites)
        }
    }

    @Test
    fun `a correction that waits changes the value and nothing the server added`() = onMain {
        val store = store(Answer(503))
        assertFalse(store.update(row, MeasurementValue.Scalar(71.0), row.recordedAt, "after"))
        assertEquals(listOf(row.copy(value = MeasurementValue.Scalar(71.0), note = "after")), store.recent)
    }

    @Test
    fun `a captured reading settles once the server has it, one corrected past the store when it says so`() = onMain {
        val store = store(Answer.data("""{"id":"new","type":"WEIGHT","value":71,"unit":"kg","measuredAt":"2023-11-14T22:13:20Z"}"""))
        val before = store.settledWrites
        assertEquals(MedicationsStore.WriteOutcome.Success, store.captureReturningOutcome(MetricKind.weight, MeasurementValue.Scalar(71.0), note = null))
        assertEquals(before + 1, store.settledWrites)
        store.noteCorrectionSettled()
        assertEquals(before + 2, store.settledWrites)
    }
}
