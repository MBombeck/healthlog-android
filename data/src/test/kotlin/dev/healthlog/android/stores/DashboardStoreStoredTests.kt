package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.DashboardSummary
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.hlJson
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The start page without a connection: the last known values with their time, and nothing else. */
class DashboardStoreStoredTests : StoreTest() {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val shelf by lazy { SWRCache.makeInMemory(context) }

    @Before
    fun holdTheClock() {
        LocaleFormats.current = IcuFormats
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
        server.answer = { Answer.lost }
    }

    @After
    fun release() = HLClock.release()

    private class Reach(private val online: Boolean) : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(online)
        override suspend fun isCurrentlyOnline() = online
    }

    private fun store(online: Boolean = false) =
        SWRCoordinator(shelf, Reach(online)).let { DashboardStore(DashboardRepository(world.api), swr = it) }

    private fun summary(weight: Double) = """{"greeting":{"salutation":"Good evening","date":"2026-12-23T19:00:00.000Z"},
        "compliance":{"scheduledToday":3,"takenToday":3},
        "metrics":[{"id":"weight","kind":"weight","title":"Weight","latestValue":$weight,"unit":"kg","trend":"flat","sparkline":[81.0,$weight],"updatedAt":"2026-12-23T06:00:00.000Z"}]}"""

    private suspend fun keep(day: String, storedAt: Instant, weight: Double = 80.0) {
        // Read once, so the row is what the app itself writes.
        val row = hlJson.encodeToString(DashboardSummary.serializer(), hlJson.decodeFromString(DashboardSummary.serializer(), summary(weight)))
        shelf.write(CacheKey.DashboardSummary(day), row.encodeToByteArray(), at = storedAt)
    }

    @Test
    fun `the stored values say since when they stand`() = onMain {
        val storedAt = now - Duration.ofHours(2)
        keep("2026-12-24", storedAt)
        val store = store()
        store.load()
        assertEquals(80.0, store.summary?.metrics?.single()?.latestValue)
        assertEquals(storedAt, store.summaryStoredAt)
        assertEquals("not the moment of the look", storedAt, store.lastUpdatedAt)
        assertNotNull(store.storedAgeCaption())
        assertEquals("the doses of today are still those of today", 3, store.summary?.compliance?.scheduledToday)
        assertFalse(store.showsEarlierDay)
    }

    @Test
    fun `an answer takes the age away`() = onMain {
        keep("2026-12-24", now - Duration.ofHours(2))
        server.answer = { Answer.data(summary(79.0)) }
        val store = store(online = true)
        store.load()
        assertEquals(79.0, store.summary?.metrics?.single()?.latestValue)
        assertNull(store.storedAgeCaption())
        assertEquals(now, store.lastUpdatedAt)
    }

    @Test
    fun `the first start of a day has the tiles of the last one and nothing about today`() = onMain {
        val storedAt = now - Duration.ofHours(17)
        keep("2026-12-20", now - Duration.ofDays(4), weight = 90.0)
        keep("2026-12-23", storedAt)
        // Without a network, and with one that leads nowhere.
        for (online in listOf(false, true)) {
            val store = store(online)
            store.load()
            assertEquals("online $online", 80.0, store.summary?.metrics?.single()?.latestValue)
            assertEquals(storedAt, store.summaryStoredAt)
            assertNotNull(store.storedAgeCaption())
            assertTrue(store.showsEarlierDay)
            assertEquals("three doses taken were those of yesterday", 0, store.summary?.compliance?.scheduledToday)
            assertEquals("", store.summary?.greeting?.salutation)
            assertFalse(store.isLoading)
        }
    }

    @Test
    fun `with nothing stored nothing is shown`() = onMain {
        val store = store()
        store.load()
        assertNull(store.summary)
        assertNull(store.storedAgeCaption())
        assertNotNull(store.error)
    }

    @Test
    fun `a refusal is no missing connection`() = onMain {
        keep("2026-12-23", now - Duration.ofHours(17))
        server.answer = { Answer.refusal(403, "dashboard.summary") }
        val store = store(online = true)
        store.load()
        assertNull(store.summary)
        assertNull(store.storedAgeCaption())
    }

    @Test
    fun `the readings behind the tiles count too, the oldest gives the time`() = onMain {
        keep("2026-12-24", now - Duration.ofHours(1))
        val pageAt = now - Duration.ofHours(5)
        shelf.write(
            CacheKey.MeasurementsRecent(limit = 400), """[]""".encodeToByteArray(), at = pageAt,
        )
        val swr = SWRCoordinator(shelf, Reach(online = false))
        val store = DashboardStore(DashboardRepository(world.api), swr = swr)
        val repo = MeasurementsRepository(world.api, swr = swr)
        store.load()
        val alone = store.storedAgeCaption()
        store.refreshMetricStates(listOf(MetricKind.weight), repo, now = now)
        store.noteReadingsAge(repo)
        assertEquals(pageAt, store.readingsStoredAt)
        assertTrue("$alone", alone != null && alone != store.storedAgeCaption())
    }

    @Test
    fun `a sign-out takes the values and their time`() = onMain {
        keep("2026-12-23", now - Duration.ofHours(17))
        val store = store()
        store.load()
        store.readingsStoredAt = now - Duration.ofHours(17)
        store.clearOnLogout()
        assertNull(store.summary)
        assertNull(store.storedAgeCaption())
        assertFalse(store.showsEarlierDay)
    }
}
