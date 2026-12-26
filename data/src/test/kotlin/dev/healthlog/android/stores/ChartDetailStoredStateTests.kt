package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.hasValue
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The page of a metric opens with what the phone last knew, and never without saying how old it is. */
class ChartDetailStoredStateTests : StoreTest() {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val cache by lazy { SWRCache.makeInMemory(context) }
    private val wire = CountDownLatch(1)

    @Before
    fun holdTheClock() {
        LocaleFormats.current = IcuFormats
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
    }

    @After
    fun release() {
        wire.countDown()
        HLClock.release()
    }

    private class Reach(private val online: Boolean) : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(online)
        override suspend fun isCurrentlyOnline() = online
    }

    private fun hoursAgo(hours: Double) = now.addingTimeInterval(-hours * 3600)

    private fun store(kind: MetricKind = MetricKind.weight, status: Int = 200, online: Boolean = true): ChartDetailStore {
        server.answer = answer@{ request ->
            val path = request.url.encodedPath
            if (!path.startsWith("/api/measurements")) return@answer Answer(404)
            wire.await(30, TimeUnit.SECONDS)
            when {
                status != 200 -> Answer.refusal(status, "http.refused", "boom")
                path.endsWith("/series") -> Answer.data(
                    """{"kind":"weight","points":[{"id":"n1","at":"${hoursAgo(48.0)}","value":90},{"id":"n2","at":"${hoursAgo(1.0)}","value":91}],
                        "stats":{"mean":90.5,"min":90,"max":91,"stdDev":0.5,"count":2}}""",
                )
                else -> Answer.data("""{"measurements":[{"id":"n2","type":"WEIGHT","value":91,"unit":"kg","measuredAt":"${hoursAgo(1.0)}","source":"MANUAL"}]}""")
            }
        }
        val swr = SWRCoordinator(cache, Reach(online))
        return ChartDetailStore(kind, MeasurementsRepository(world.api, swr = swr), MetricInsightsRepository(world.api), heightCmProvider = { 180.0 })
    }

    /** The rows of an earlier run, written [age] seconds ago. */
    private suspend fun seed(age: Double, page: Boolean = true): Instant {
        val writtenAt = now.addingTimeInterval(-age)
        val points = listOf(3.0, 1.0).map { SeriesPoint(id = "s$it", at = writtenAt.addingTimeInterval(-it * 86_400), value = 80.0) }
        val series = MeasurementSeries(MetricKind.weight, points, SeriesStats(mean = 80.0, min = 80.0, max = 80.0, stdDev = 0.0, count = 2))
        cache.write(CacheKey.MeasurementSeries(MetricKind.weight, days = 30), encodeJSON(series), at = writtenAt)
        if (page) {
            val reading = Measurement(id = "s1.0", kind = MetricKind.weight, recordedAt = points[1].at, value = MeasurementValue.Scalar(80.0))
            cache.write(CacheKey.MeasurementsRecentKind(type = "WEIGHT", limit = 400), encodeJSON(listOf(reading)), at = writtenAt)
        }
        return writtenAt
    }

    private val ChartDetailStore.drawn: List<Double> get() = chartPoints.map { it.value }

    @Test
    fun `the last known curve and reading stand with their age while the server is asked, then give way`() = onMain {
        val store = store()
        val writtenAt = seed(age = 3600.0)
        val load = launch { store.load() }
        repeat(1000) { if (store.storedStateFrom == null) delay(5) }
        assertEquals("nothing was drawn while the server was asked", writtenAt, store.storedStateFrom)
        assertTrue("the card stays dimmed until the answer lands", store.isLoading)
        assertEquals(listOf(80.0, 80.0), store.drawn)
        assertEquals("the reading, not a bucket of the series", 80.0, store.latestPoint?.value)
        assertTrue(store.dataState.hasValue)
        val oldLine = checkNotNull(store.pageAgeCaption()) { "an old state without its age" }
        assertEquals(oldLine, store.pageAgeLine())
        assertNull("a verdict has no age of its own and waits", store.rangeChange)

        wire.countDown()
        load.join()
        assertEquals(listOf(90.0, 91.0), store.drawn)
        assertEquals(91.0, store.latestPoint?.value)
        assertNull(store.storedStateFrom)
        assertNull(store.pageAgeCaption())
        assertEquals(now, store.storedStateGaveWayAt)
        assertNotNull("the line stays, so nothing under it jumps", store.pageAgeLine())
        assertNotEquals(oldLine, store.pageAgeLine())
    }

    @Test
    fun `when the server fails it stays, with its age and the error`() = onMain {
        wire.countDown()
        val store = store(status = 400)
        seed(age = 3600.0)
        store.load()
        assertNotNull(store.error)
        assertEquals(listOf(80.0, 80.0), store.drawn)
        assertNotNull(store.pageAgeCaption())
    }

    /** Not this account's any more, or gone: with its age it would still be shown to the wrong person. */
    @Test
    fun `what the server denies does not stay, on any kind of page`() = onMain {
        wire.countDown()
        for (status in listOf(403, 404)) for (kind in listOf(MetricKind.weight, MetricKind.activeEnergy, MetricKind.bmi)) {
            cache.invalidateAll()
            val writtenAt = seed(age = 3600.0)
            val rows = listOf(Measurement(id = "e", kind = MetricKind.activeEnergy, recordedAt = writtenAt.addingTimeInterval(-3600.0), value = MeasurementValue.Scalar(400.0)))
            cache.write(CacheKey.MeasurementsRecentKind(type = "ACTIVE_ENERGY_BURNED:day", limit = 400), encodeJSON(rows), at = writtenAt)
            val store = store(kind = kind, status = status)
            store.showStoredStateIfEmpty(range = ChartDetailRange.month, limit = 400)
            store.load()
            val what = "$kind after $status"
            assertNotNull(what, store.error)
            assertEquals(what, emptyList<Double>(), store.drawn)
            assertEquals(what, 0, store.recentInRange.size)
            assertNull(what, store.latestPoint)
            assertNull(what, store.pageAgeCaption())
            assertFalse(what, store.dataState.hasValue)
        }
    }

    @Test
    fun `too old or only half there, the page waits for the server`() = onMain {
        for ((age, page) in listOf(2 * 86_400.0 to true, 3600.0 to false)) {
            cache.invalidateAll()
            val store = store()
            seed(age, page)
            store.showStoredStateIfEmpty(range = ChartDetailRange.month, limit = 400)
            assertNull("age $age, page $page", store.series)
            assertNull(store.storedStateFrom)
        }
        assertTrue("the window of a day moves within hours", ChartDetailStore.storedStateLimit(rangeDays = 1) < 4 * 3600)
        for (days in listOf(7, 3650)) assertEquals(86_400.0, ChartDetailStore.storedStateLimit(rangeDays = days), 0.0)
    }

    @Test
    fun `what already stands on the page is not replaced by something older`() = onMain {
        wire.countDown()
        val store = store()
        store.load()
        assertEquals(91.0, store.latestPoint?.value)
        assertNull("current from the start, so there is no line", store.pageAgeLine())
        assertEquals("the stored one behind the headline, which knows where it came from", "n2", store.headlineReading?.id)
        seed(age = 3600.0)
        store.showStoredStateIfEmpty(range = ChartDetailRange.month, limit = 400)
        assertEquals(91.0, store.latestPoint?.value)
        assertNull(store.storedStateFrom)
    }

    @Test
    fun `without a connection it is shown with its age, however old it is`() = onMain {
        for (age in listOf(3600.0, 5 * 86_400.0)) {
            val store = store(online = false)
            val writtenAt = seed(age)
            store.load()
            assertNull(store.error)
            assertFalse(store.isLoading)
            assertEquals("age $age", 80.0, store.latestPoint?.value)
            assertEquals("old values without their age", writtenAt, store.storedStateFrom)
            assertNotNull(store.pageAgeCaption())
            assertNotNull("the full screen and TalkBack say it too", store.chartAgeCaption())
            assertNull(store.rangeChange)
        }
    }

    @Test
    fun `the body mass index made from an old weight carries that age`() = onMain {
        val store = store(kind = MetricKind.bmi, online = false)
        seed(age = 3600.0)
        store.load()
        assertEquals(2, store.chartPoints.size)
        assertNotNull(store.pageAgeCaption())
        assertNull("nobody measured it", store.headlineReading)
    }

    @Test
    fun `a kind without a series keeps what it has when the server fails`() = onMain {
        wire.countDown()
        val store = store(kind = MetricKind.activeEnergy, status = 500)
        val writtenAt = now.addingTimeInterval(-3600.0)
        val rows = listOf(2.0, 1.0).map {
            Measurement(id = "e$it", kind = MetricKind.activeEnergy, recordedAt = writtenAt.addingTimeInterval(-it * 86_400), value = MeasurementValue.Scalar(400.0))
        }
        cache.write(CacheKey.MeasurementsRecentKind(type = "ACTIVE_ENERGY_BURNED:day", limit = 400), encodeJSON(rows), at = writtenAt)
        for (round in 1..2) {
            store.load()
            assertNotNull("round $round", store.error)
            assertEquals("round $round: the readings are gone", 2, store.recentInRange.size)
            assertEquals(400.0, store.latestPoint?.value)
            assertTrue(store.dataState.hasValue)
            assertNotNull(store.pageAgeCaption())
        }
    }

    @Test
    fun `a part of the day is old once a newer read of it failed, and only then`() = onMain {
        val store = store(kind = MetricKind.bloodPressure)
        val readAt = now.addingTimeInterval(-7200.0)
        store.partOfDayChart = PartOfDayChart(part = BloodPressureTimeOfDay.Part.morning, phase = PartOfDayChart.Phase.loaded, readAt = readAt)
        assertNull(store.pageAgeCaption())
        store.partOfDayChart = store.partOfDayChart.copy(phase = PartOfDayChart.Phase.failed)
        assertNotNull(store.chartAgeCaption())
        assertNotNull(store.pageAgeCaption())
        store.partOfDayChart = store.partOfDayChart.copy(phase = PartOfDayChart.Phase.loaded)
        store.storedStateFrom = readAt
        assertNull(store.chartAgeCaption())
        assertNotNull(store.pageAgeCaption())
    }
}
