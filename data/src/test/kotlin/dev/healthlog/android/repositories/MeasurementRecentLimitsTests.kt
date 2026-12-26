package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MeasurementRecentLimits
import dev.healthlog.android.cache.MutationKind
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.services.ReachabilityProviding
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One list of lengths for what is stored and for what a write clears. The writes themselves come with the page of the readings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MeasurementRecentLimitsTests {
    @get:Rule
    val server = TestServer()

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val shelf = SWRCache.makeInMemory(context)
    private val swr = SWRCoordinator(shelf, Online)

    @Before
    fun prepare() {
        server.answer = { Answer.data("""{"measurements":[]}""") }
    }

    private fun repository() = MeasurementsRepository(World(server).api, swr)

    /** A row stays for a start without a connection, but only an old one. Null: it is gone. */
    private suspend fun isOld(key: CacheKey): Boolean? = shelf.readPayload(key)?.isStale(per = key)

    @Test
    fun `every stored list of a kind is old after a write of that kind`() = runBlocking {
        for (kind in listOf(MetricKind.bloodPressure, MetricKind.weight, MetricKind.glucose, MetricKind.activeEnergy)) {
            val keys = MeasurementRecentLimits.kindScopedKeys(`for` = kind) + MeasurementRecentLimits.recentPageKeys
            for (key in keys) shelf.write(key, payload = "[]".encodeToByteArray())
            swr.invalidate(MutationKind.MeasurementChange(kind).affectedKeys(profileTimeZone = ZoneId.of("Europe/Berlin")))
            for (key in keys) assertEquals(key.canonicalString, true, isOld(key))
        }
    }

    @Test
    fun `the blood pressure read after a write asks the server again`() = runBlocking {
        val repo = repository()
        repo.recent(MetricKind.bloodPressure, limit = 400)
        assertEquals("one list for each half", 2, server.asked.size)
        repo.recent(MetricKind.bloodPressure, limit = 400)
        assertEquals("the second reading is stored", 2, server.asked.size)
        swr.invalidate(MutationKind.MeasurementChange(MetricKind.bloodPressure).affectedKeys)
        repo.recent(MetricKind.bloodPressure, limit = 400)
        assertEquals(4, server.asked.size)
    }

    @Test
    fun `a longer list no write would clear is not stored`() = runBlocking {
        for (limit in listOf(7, 50, 60, 400, 2000)) assertTrue("$limit", MeasurementRecentLimits.isCached(limit))
        assertFalse(MeasurementRecentLimits.isCached(800))
        val repo = repository()
        repeat(2) { repo.recent(MetricKind.weight, limit = 800) }
        assertEquals(2, server.asked.size)
        assertNull(shelf.readPayload(CacheKey.MeasurementsRecentKind(type = "WEIGHT", limit = 800)))
    }
}
