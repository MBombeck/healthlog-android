package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MeasurementsRepository
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** A reading that is being saved while a load puts another list in the place of the one it stands in. */
class MeasurementsStoreIntegrityFixTests : StoreTest() {
    @Test
    fun `a saved reading outlives a load that threw its row away`() = onMain {
        val goesOn = CountDownLatch(1)
        server.answer = {
            goesOn.await(20, TimeUnit.SECONDS)
            Answer.data("""{"id":"server-new","type":"WEIGHT","value":80,"unit":"kg","measuredAt":"2023-11-14T22:13:20Z","source":"MANUAL"}""")
        }
        val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = UndoCoordinator())
        val outcome = async { store.captureReturningOutcome(MetricKind.weight, MeasurementValue.Scalar(80.0), note = null) }
        withTimeout(10.seconds) { while (server.asked.isEmpty()) delay(5) }
        store.recent = listOf(
            Measurement(id = "other-1", kind = MetricKind.weight, recordedAt = Instant.ofEpochSecond(1_699_900_000), value = MeasurementValue.Scalar(70.0)),
        )
        goesOn.countDown()
        assertEquals(MedicationsStore.WriteOutcome.Success, outcome.await())
        assertEquals(setOf("server-new", "other-1"), store.recent.map { it.id }.toSet())
    }
}
