package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.latestMeasurement
import dev.healthlog.android.models.latestNameable
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Two of the same moment. Every place takes the first, as `max(by:)` does, or two of them would show different numbers. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EqualMomentsTest {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val at = Instant.parse("2026-12-24T08:00:00Z")

    @Before
    fun holdTheClock() {
        Dispatchers.setMain(main)
        HLClock.hold(at.plusSeconds(3600), ZoneId.of("Europe/Berlin"))
    }

    @After
    fun releaseTheClock() {
        HLClock.release()
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `the tile of the mood shows the first of two`() {
        val entries = listOf(MoodEntry(id = "first", recordedAt = at, score = 4), MoodEntry(id = "second", recordedAt = at, score = 2))
        val latest = DashboardStore.moodTileState(entries).latestMeasurement
        assertEquals("first" to 4.0, latest?.id to latest?.value?.primaryComponent)
        assertEquals("as everywhere else", latest?.id, MoodEntry.latestNameable(entries)?.entry?.id)
    }

    @Test
    fun `the page of a metric shows the first of two`() = runBlocking {
        fun row(id: String, value: Int) = """
            {"id":"$id","userId":"hermetic-user","type":"WEIGHT","value":$value,"unit":"kg","source":"MANUAL","notes":null,"externalId":null,
             "glucoseContext":null,"measuredAt":"$at","createdAt":"$at","updatedAt":"$at"}
        """
        server.answer = { request ->
            when (request.url.encodedPath) {
                "/api/measurements" ->
                    Answer.data("""{"measurements":[${row("first", 81)},${row("second", 80)}],"meta":{"total":2,"limit":400,"offset":0}}""")
                "/api/measurements/series" ->
                    Answer.data("""{"kind":"weight","points":[],"stats":{"mean":0,"min":0,"max":0,"stdDev":0,"count":0}}""")
                else -> Answer(404)
            }
        }
        val api = World(server).api
        withContext(Dispatchers.Main) {
            val store = ChartDetailStore(MetricKind.weight, MeasurementsRepository(api), MetricInsightsRepository(api), resolveLocale = { "en" })
            store.load()
            assertEquals("first", store.latestRawMeasurement?.id)
            assertEquals("first", store.dataState.latestMeasurement?.id)
        }
    }
}
