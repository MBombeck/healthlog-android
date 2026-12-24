package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricSeriesProjection
import dev.healthlog.android.repositories.MeasurementsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Steps push each other out of the newest 400 readings, so they come by day from the series. */
class MeasurementsStoreSeriesBackedTests : StoreTest() {
    private val points = (0..4).joinToString { """{"id":"steps-day-$it","at":"2023-11-1${4 + it}T22:13:20Z","value":${8000 + it * 500}}""" }

    private suspend fun loaded(): MeasurementsStore {
        server.answer = {
            if ("series" in it.url.encodedPath) {
                Answer.data("""{"kind":"steps","points":[$points],"stats":{"mean":9000,"min":8000,"max":10000,"stdDev":700,"count":5}}""")
            } else {
                Answer.data(
                    """{"measurements":[{"id":"w-1","type":"WEIGHT","value":72.5,"unit":"kg","measuredAt":"2023-11-14T22:13:20Z","source":"MANUAL"}],
                     "meta":{"total":1,"limit":400,"offset":0}}""",
                )
            }
        }
        val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox))
        store.load(limit = 400)
        store.hydrateSeriesBackedKinds(checkNotNull(store.captureAuthenticatedSessionLease()))
        return store
    }

    @Test
    fun `the steps come from their series and go with the account`() = onMain {
        val store = loaded()
        assertTrue(store.recent.none { it.kind == MetricKind.steps })
        val steps = store.seriesBackedByKind[MetricKind.steps].orEmpty()
        assertEquals(List(5) { "steps-day-$it" }, steps.map { it.id }.sorted())
        assertTrue(steps.all { it.kind == MetricKind.steps })
        assertEquals(5, MetricSeriesProjection.project(steps, MetricKind.steps).size)
        assertNull(store.seriesBackedByKind[MetricKind.weight])
        store.clearOnLogout()
        assertNull(store.seriesBackedByKind[MetricKind.steps])
    }

    @Test
    fun `a load does not ask for steps nobody shows`() = onMain {
        val store = loaded()
        store.seriesHydrationTask?.join()
        server.requests.clear()
        store.load(limit = 400, force = true)
        store.seriesHydrationTask?.join()
        assertTrue(server.requests.none { "series" in it.url.encodedPath })
        store.showsSeriesBacked = { true }
        store.load(limit = 400, force = true)
        store.seriesHydrationTask?.join()
        assertEquals(1, server.requests.count { "series" in it.url.encodedPath })
    }
}
