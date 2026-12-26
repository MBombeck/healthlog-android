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
                request.method != "GET" -> if (writeStatus == 200) Answer.data("""{"id":"new","customMetricId":"m","value":3,"unit":"kg","measuredAt":"2026-11-22T08:00:00Z","deleted":true}""") else Answer(writeStatus, """{"data":null,"error":"refused"}""")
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

    // MARK: - More values than one page holds

    /** The values of the server, the newest first, answered in pages. */
    private fun paged(ids: MutableList<String>, before: (offset: Int) -> Unit = {}): CustomMetricsStore = store().also {
        val list = server.answer
        server.answer = { request ->
            if (request.method != "GET" || !request.url.encodedPath.endsWith("/entries")) {
                list(request)
            } else {
                val offset = request.url.queryParameter("offset")!!.toInt()
                before(offset)
                val rows = ids.drop(offset).take(CustomMetricsStore.entriesPageSize).joinToString(",") { id ->
                    """{"id":"$id","customMetricId":"m","value":3,"unit":"kg","measuredAt":"${java.time.Instant.parse("2026-01-01T08:00:00Z").plusSeconds(id.drop(1).toLong() * 60)}"}"""
                }
                Answer.data("""{"entries":[$rows],"meta":{"total":${ids.size},"limit":500,"offset":$offset}}""")
            }
        }
    }

    private fun values(count: Int) = (count downTo 1).mapTo(mutableListOf()) { "v$it" }

    @Test
    fun `the next page follows the first`() = onMain {
        val ids = values(520)
        val store = paged(ids)
        store.loadEntries("m")
        store.loadMoreEntries("m")
        assertEquals(ids, store.values)
        assertFalse(store.hasMoreEntries("m"))
        assertEquals("the first is not asked again", 2, server.asked.size)
    }

    @Test
    fun `a value logged elsewhere meanwhile is shown, and none stands there twice`() = onMain {
        val ids = values(520)
        val store = paged(ids)
        store.loadEntries("m")
        ids.add(0, "v521")
        store.loadMoreEntries("m")
        assertEquals(ids, store.values)
        assertEquals(521, store.entryTotalByMetric["m"])
        assertFalse(store.hasMoreEntries("m"))
    }

    @Test
    fun `a value deleted elsewhere meanwhile leaves no gap, also where another came for it`() = onMain {
        val ids = values(520)
        val store = paged(ids)
        store.loadEntries("m")
        ids.remove("v300")
        store.loadMoreEntries("m")
        assertEquals(ids, store.values)

        val others = values(1200)
        val second = paged(others)
        second.loadEntries("m")
        others.remove("v900")
        others.add(0, "v1201")
        second.loadMoreEntries("m")
        others.add(0, "v1202")
        second.loadMoreEntries("m")
        assertEquals(others, second.values)
    }

    @Test
    fun `a value that waits for the server is not counted into the page and stays`() = onMain {
        val ids = values(520)
        val store = paged(ids)
        store.loadEntries("m")
        writeStatus = 503
        assertTrue(store.createEntry("m", CustomMetricEntryCreate(9.0, "2026-11-25T08:00:00Z", null)))
        store.loadMoreEntries("m")
        assertTrue(store.values.first().startsWith("optimistic-"))
        assertEquals(ids, store.values.drop(1))
        assertEquals(521, store.entryTotalByMetric["m"])
    }

    @Test
    fun `a page that comes after the sign-out is dropped`() = onMain {
        val latch = CountDownLatch(1)
        val store = paged(values(520)) { offset -> if (offset > 0) latch.await(20, TimeUnit.SECONDS) }
        store.loadEntries("m")
        val more = launch { store.loadMoreEntries("m") }
        while (server.asked.size < 2) kotlinx.coroutines.delay(5)
        store.clearOnLogout()
        latch.countDown()
        more.join()
        assertTrue(store.values.isEmpty())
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
