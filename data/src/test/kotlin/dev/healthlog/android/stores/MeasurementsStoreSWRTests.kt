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
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a page of readings shows first: what is stored, then what the server says. */
class MeasurementsStoreSWRTests : StoreTest() {
    private class Connection(private val isOnline: Boolean) : ReachabilityProviding {
        override val isOnlineStream: Flow<Boolean> = MutableStateFlow(isOnline)
        override suspend fun isCurrentlyOnline(): Boolean = isOnline
    }

    private fun weight(id: String, second: Long, value: Double = 72.0) =
        Measurement(id = id, kind = MetricKind.weight, recordedAt = Instant.ofEpochSecond(second), value = MeasurementValue.Scalar(value))

    private fun wire(vararg ids: String) = ids.joinToString(prefix = "[", postfix = "]") {
        """{"id":"$it","type":"WEIGHT","value":72.5,"unit":"kg","measuredAt":"2023-11-14T22:13:20Z","source":"MANUAL"}"""
    }

    private fun page(vararg ids: String) =
        Answer.data("""{"measurements":${wire(*ids)},"meta":{"total":${ids.size},"limit":400,"offset":0}}""")

    private fun store(swr: SWRCoordinator?) = MeasurementsStore(MeasurementsRepository(world.api, swr = swr, outbox = world.outbox), swr = swr)

    @Test
    fun `without anything stored the page comes from the server`() = onMain {
        server.answer = { page("srv-1") }
        for (swr in listOf(SWRCoordinator(SWRCache.makeInMemory(context), Connection(isOnline = true)), null)) {
            val store = store(swr)
            store.load(limit = 400)
            assertEquals(listOf("srv-1"), store.recent.map { it.id })
            assertFalse(store.isShowingStaleCache)
            assertNotNull(store.lastUpdatedAt)
            assertFalse(store.isLoading)
        }
    }

    @Test
    fun `without a network the stored page is shown, and says that it is old`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        shelf.write(CacheKey.MeasurementsRecent(limit = 400), encodeJSON((0..4).map { weight("m-$it", 1_700_000_000L + it * 60) }))
        val store = store(SWRCoordinator(shelf, Connection(isOnline = false)))
        store.load(limit = 400)
        assertEquals(5, store.recent.size)
        assertTrue(store.isShowingStaleCache)
        assertNotNull(store.lastUpdatedAt)
        assertFalse(store.isLoading)
    }

    @Test
    fun `a sign-out takes the page and its age`() = onMain {
        server.answer = { page("srv-1") }
        val store = store(swr = null)
        store.load(limit = 400)
        store.clearOnLogout()
        assertEquals(0, store.recent.size)
        assertNull(store.lastUpdatedAt)
        assertFalse(store.isShowingStaleCache)
    }
}

// Left out: PrefetchSeriesKindsTests. The warming up of the series comes with the insights.
