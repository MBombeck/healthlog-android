package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.repositories.CustomMetricsRepository
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The metrics of a person's own: what is deleted elsewhere goes, what waits stays, and nobody sees the account before. */
class CustomMetricsStoreTests : StoreTest() {
    private var latest = """{"value":2,"unit":"kg","measuredAt":"2026-11-20T08:00:00Z"}"""
    private var writeStatus = 200
    private var listLatch: CountDownLatch? = null

    private fun store(): CustomMetricsStore {
        server.answer = { request ->
            when {
                request.method != "GET" -> if (writeStatus == 200) Answer.data("""{"id":"new","customMetricId":"m","value":3,"unit":"kg","measuredAt":"2026-11-22T08:00:00Z","deleted":true}""") else Answer(writeStatus)
                request.url.encodedPath.endsWith("/entries") -> Answer.data(
                    """{"entries":[{"id":"e3","customMetricId":"m","value":3,"unit":"kg","measuredAt":"2026-11-21T08:00:00Z"},{"id":"e2","customMetricId":"m","value":2,"unit":"kg","measuredAt":"2026-11-20T08:00:00Z"}],"meta":{"total":2,"limit":500,"offset":0}}""",
                )
                else -> {
                    listLatch?.await(20, TimeUnit.SECONDS)
                    Answer.data("""{"customMetrics":[{"id":"m","name":"Griffkraft","unit":"kg","latest":$latest,"entryCount":2}],"meta":{"total":1}}""")
                }
            }
        }
        return CustomMetricsStore(CustomMetricsRepository(world.api, world.outbox), UndoCoordinator())
    }

    private val CustomMetricsStore.values get() = entries(`for` = "m").map { it.id }

    @Test
    fun `a value that is newer than the newest one the server names was deleted elsewhere`() = onMain {
        val store = store()
        store.loadEntries("m")
        assertEquals(listOf("e3", "e2"), store.values)
        store.load()
        assertEquals(listOf("e2"), store.values)
        assertEquals(1, store.entryTotalByMetric["m"])
    }

    @Test
    fun `a value that still waits for the server is not taken for a deleted one`() = onMain {
        val store = store()
        store.load()
        writeStatus = 503
        assertTrue(store.createEntry("m", CustomMetricEntryCreate(9.0, "2026-11-25T08:00:00Z", null)))
        store.load()
        assertEquals(1, store.values.size)
        assertTrue(store.values.single().startsWith("optimistic-"))
    }

    @Test
    fun `two reads at once are one, and both wait for the answer`() = onMain {
        val latch = CountDownLatch(1).also { listLatch = it }
        val store = store()
        val first = launch { store.load() }
        val second = launch { store.load() }
        latch.countDown()
        first.join()
        second.join()
        assertEquals(1, server.asked.size)
        assertEquals(1, store.metrics.size)
    }

    @Test
    fun `an answer that comes after the sign-out is dropped`() = onMain {
        val latch = CountDownLatch(1).also { listLatch = it }
        val store = store()
        val load = launch { store.load() }
        while (server.asked.isEmpty()) kotlinx.coroutines.delay(5)
        store.clearOnLogout()
        latch.countDown()
        load.join()
        assertTrue(store.metrics.isEmpty())
        assertFalse(store.hasLoaded || store.isLoading)
        assertNull(store.lastError)
    }

    @Test
    fun `a refused deletion brings the value back, a name in use is told apart`() = onMain {
        val store = store()
        store.loadEntries("m")
        writeStatus = 422
        assertFalse(store.deleteEntry("m", "e2"))
        assertEquals(listOf("e3", "e2"), store.values)
        writeStatus = 409
        assertFalse(store.createMetric(CustomMetricCreate("Griffkraft", "kg", null, null, null, null, false)))
        assertTrue(store.lastErrorWasDuplicateName)
    }
}
