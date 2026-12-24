package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A page the server wrote before a delete must not bring the row back. */
class MeasurementsStoreGhostRowH3Tests : StoreTest() {
    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private fun weight(id: String, second: Long) =
        Measurement(id = id, kind = MetricKind.weight, recordedAt = Instant.ofEpochSecond(second), value = MeasurementValue.Scalar(72.0))

    private val stale = Answer.data(
        """{"measurements":[
         {"id":"A","type":"WEIGHT","value":72,"unit":"kg","measuredAt":"2023-11-14T22:15:00Z","source":"MANUAL"},
         {"id":"M","type":"WEIGHT","value":72,"unit":"kg","measuredAt":"2023-11-14T22:13:20Z","source":"MANUAL"}],
         "meta":{"total":2,"limit":400,"offset":0}}""",
    )

    @Test
    fun `an answer from before a delete does not bring the row back`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        val deleted = weight("M", 1_700_000_000)
        // Old enough to be asked for again.
        shelf.write(CacheKey.MeasurementsRecent(limit = 400), encodeJSON(listOf(weight("A", 1_700_000_100), deleted)), at = HLClock.now().minusSeconds(120))
        val goesOn = CountDownLatch(1)
        val asked = CountDownLatch(1)
        server.answer = { request ->
            when {
                request.method == "DELETE" -> Answer(204)
                request.url.encodedPath == "/api/measurements" && request.url.queryParameter("type") == null -> {
                    asked.countDown()
                    goesOn.await(20, TimeUnit.SECONDS)
                    stale
                }
                else -> Answer(404)
            }
        }
        val swr = SWRCoordinator(shelf, Online)
        val store = MeasurementsStore(MeasurementsRepository(world.api, swr = swr, outbox = world.outbox), swr = swr)
        val loading = launch { store.load(limit = 400) }
        withTimeout(10.seconds) { while (asked.count > 0 || store.recent.size < 2) delay(5) }
        assertTrue(store.delete(deleted))
        assertEquals(listOf("A"), store.recent.map { it.id })
        goesOn.countDown()
        loading.join()
        assertEquals(listOf("A"), store.recent.map { it.id })
    }
}
