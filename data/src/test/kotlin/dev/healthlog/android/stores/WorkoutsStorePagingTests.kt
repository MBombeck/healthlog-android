package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.WorkoutsRepository
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of workouts goes on to its end, in the order of the server, also while the server's list changes. */
class WorkoutsStorePagingTests : StoreTest() {
    private data class Row(val id: String, val sport: String, val startedAt: Instant)

    private data class Asked(val offset: Int, val limit: Int, val sportType: String?)

    /** The newest first, one a day. */
    private val rows = (0L until 730L).mapTo(mutableListOf()) {
        Row(id = "w%04d".format(it), sport = if (it % 3 == 0L) "running" else "walking", startedAt = newest.minusSeconds(it * 86_400))
    }
    private val asked = CopyOnWriteArrayList<Asked>()
    private val offsets: List<Int>
        get() = asked.map { it.offset }

    @Volatile
    private var failing: Int? = null

    @Volatile
    private var answersEmpty = false

    @Volatile
    private var heldBack: Int? = null
    private val reached = CountDownLatch(1)
    private val released = CountDownLatch(1)
    private var now: Instant = newest

    private fun held(sport: String?): List<Row> = synchronized(rows) { rows.filter { sport == null || it.sport == sport } }

    private fun ids(sport: String? = null): List<String> = held(sport).map { it.id }

    private fun addNewest() = change { add(0, Row("w-new", "walking", startedAt = newest.plusSeconds(3600))) }

    private fun change(body: MutableList<Row>.() -> Unit) = synchronized(rows) { rows.body() }

    private fun respond(request: RecordedRequest): Answer {
        val entry = Asked(
            offset = request.url.queryParameter("offset")?.toInt() ?: 0,
            limit = request.url.queryParameter("limit")?.toInt() ?: 50,
            sportType = request.url.queryParameter("sportType"),
        )
        asked += entry
        if (heldBack == entry.offset) {
            heldBack = null
            reached.countDown()
            released.await(20, TimeUnit.SECONDS)
        }
        if (failing == entry.offset) return Answer(400, """{"data":null,"error":"bad request"}""")
        val all = held(entry.sportType)
        val page = if (answersEmpty) emptyList() else all.drop(entry.offset).take(entry.limit)
        val workouts = page.joinToString(",") { """{"id":"${it.id}","startedAt":"${it.startedAt}","endedAt":null,"source":"APPLE_HEALTH"}""" }
        return Answer.data(
            """{"workouts":[$workouts],"meta":{"total":${all.size},"limit":${entry.limit},"offset":${entry.offset},"droppedDuplicates":0}}""",
        )
    }

    private fun store(): WorkoutsStore {
        server.answer = ::respond
        return WorkoutsStore(WorkoutsRepository(world.api, clock = { now }), now = { now })
    }

    private suspend fun WorkoutsStore.loadToTheEnd(): Int {
        var rounds = 0
        while (hasMorePages && rounds < 30) {
            loadNextPage()
            rounds += 1
        }
        return rounds
    }

    @Test
    fun `page by page to the end, and then nothing more is asked for`() = onMain {
        val store = store()
        store.load()
        assertEquals(50, store.workouts.size)
        assertEquals(730, store.meta?.total)
        assertTrue(store.hasMorePages)
        store.loadToTheEnd()
        assertEquals(ids(), store.workouts.map { it.id })
        assertFalse(store.hasMorePages)
        assertEquals((0..700 step 50).toList(), offsets)
        assertTrue(asked.all { it.limit == 50 })
        store.loadNextPage()
        assertEquals(15, asked.size)
    }

    @Test
    fun `rows that come into view together ask for a page once`() = onMain {
        val store = store()
        store.load()
        List(6) { launch { store.loadNextPage() } }.forEach { it.join() }
        assertEquals(listOf(0, 50), offsets)
        assertEquals(100, store.workouts.map { it.id }.toSet().size)
        assertEquals(100, store.workouts.size)
    }

    @Test
    fun `pulling down begins anew and keeps the sport`() = onMain {
        val store = store()
        store.setSportType("running")
        store.loadNextPage()
        assertEquals(100, store.workouts.size)
        store.refresh()
        assertEquals("running", store.currentSportType)
        assertEquals(50, store.currentOffset)
        assertEquals(ids("running").take(50), store.workouts.map { it.id })
        assertEquals(ids("running").size, store.meta?.total)
        assertTrue(asked.all { it.sportType == "running" })
    }

    @Test
    fun `another sport begins at its own first page`() = onMain {
        val store = store()
        store.load()
        store.loadNextPage()
        store.loadNextPage()
        assertEquals(150, store.workouts.size)
        store.setSportType("running")
        assertEquals(ids("running").take(50), store.workouts.map { it.id })
        assertEquals(ids("running").size, store.meta?.total)
        assertEquals(50, store.currentOffset)
        assertEquals(Asked(offset = 0, limit = 50, sportType = "running"), asked.last())
    }

    @Test
    fun `a new first page throws the kept ones after it away`() = onMain {
        val store = store()
        store.load()
        now = now.plusSeconds(30)
        store.loadNextPage()
        store.refresh()
        store.loadNextPage()
        assertEquals("inside the minute both are the kept ones", listOf(0, 50), offsets)
        addNewest()
        now = now.plusSeconds(31)
        store.refresh()
        store.loadNextPage()
        assertEquals(listOf(0, 50, 0, 50), offsets)
        assertEquals(ids().take(100), store.workouts.map { it.id })
    }

    @Test
    fun `a page that fails waits for somebody to try again`() = onMain {
        val store = store()
        store.load()
        failing = 50
        store.loadNextPage()
        assertNotNull(store.loadMoreError)
        assertNull("the list stays", store.error)
        assertEquals(50, store.workouts.size)
        assertFalse(store.isLoadingMore)
        store.loadNextPage()
        assertEquals(listOf(0, 50), offsets)
        failing = null
        store.retryNextPage()
        assertNull(store.loadMoreError)
        assertEquals(100, store.workouts.size)
        assertEquals(listOf(0, 50, 50), offsets)
    }

    @Test
    fun `a workout that is added meanwhile stands there once in the end`() = onMain {
        val store = store()
        store.load()
        addNewest()
        assertEquals(15, store.loadToTheEnd())
        assertEquals(731, store.meta?.total)
        assertEquals(ids(), store.workouts.map { it.id })
        assertFalse(store.hasMorePages)
        assertEquals(0, offsets.last())
    }

    @Test
    fun `one that is deleted meanwhile is gone in the end`() = onMain {
        val store = store()
        store.load()
        store.loadNextPage()
        change { removeAt(10) }
        store.loadToTheEnd()
        assertEquals(729, store.meta?.total)
        assertEquals(ids(), store.workouts.map { it.id })
        assertFalse(store.hasMorePages)
    }

    @Test
    fun `a list that became short ends`() = onMain {
        val store = store()
        store.load()
        change { subList(60, size).clear() }
        store.loadNextPage()
        assertEquals(60, store.meta?.total)
        assertEquals(60, store.workouts.size)
        store.loadNextPage()
        store.loadNextPage()
        assertFalse(store.hasMorePages)
        assertEquals(ids(), store.workouts.map { it.id })
        assertEquals(listOf(0, 50, 0), offsets)
    }

    @Test
    fun `an empty page ends the list although the total promises more`() = onMain {
        val store = store()
        store.load()
        answersEmpty = true
        store.loadNextPage()
        assertFalse(store.hasMorePages)
        store.loadNextPage()
        assertEquals(listOf(0, 50), offsets)
    }

    @Test
    fun `a page that comes after a new list is thrown away`() = onMain {
        val store = store()
        store.load()
        heldBack = 50
        val pending = launch { store.loadNextPage() }
        withContext(Dispatchers.IO) { assertTrue(reached.await(20, TimeUnit.SECONDS)) }
        assertTrue(store.isLoadingMore)
        // The first page is the kept one.
        store.refresh()
        released.countDown()
        pending.join()
        assertEquals(50, store.workouts.size)
        assertEquals(50, store.currentOffset)
        assertFalse(store.isLoadingMore)
    }

    @Test
    fun `coming back after a minute puts the new first page into the long list`() = onMain {
        val store = store()
        store.load()
        repeat(3) { store.loadNextPage() }
        store.revalidateIfStale()
        assertEquals(listOf(0, 50, 100, 150), offsets)
        addNewest()
        now = now.plusSeconds(61)
        store.revalidateIfStale()
        assertEquals(ids().take(201), store.workouts.map { it.id })
        assertEquals(731, store.meta?.total)
        assertEquals(201, store.currentOffset)
        store.loadNextPage()
        assertEquals(201, offsets.last())
        assertEquals(ids().take(251), store.workouts.map { it.id })
    }

    @Test
    fun `coming back takes out what was deleted on the first page`() = onMain {
        val store = store()
        store.load()
        repeat(2) { store.loadNextPage() }
        change { removeAt(10) }
        now = now.plusSeconds(61)
        store.revalidateIfStale()
        assertEquals(ids().take(149), store.workouts.map { it.id })
        assertEquals(729, store.meta?.total)
        assertEquals(149, store.currentOffset)
    }

    @Test
    fun `a change further back is read again with the next page`() = onMain {
        val store = store()
        store.load()
        repeat(3) { store.loadNextPage() }
        change { addAll(120, (1L..5L).map { Row("w-old-$it", "walking", startedAt = this[119].startedAt.minusSeconds(it * 60)) }) }
        now = now.plusSeconds(61)
        store.revalidateIfStale()
        assertEquals("no row goes", 200, store.workouts.size)
        assertEquals(735, store.meta?.total)
        assertTrue(store.hasMorePages)
        store.loadNextPage()
        assertEquals(listOf(50, 100, 150, 200), offsets.drop(5))
        assertEquals(ids().take(250), store.workouts.map { it.id })
        assertEquals(250, store.currentOffset)
    }

    @Test
    fun `signing out forgets where the list was`() = onMain {
        val store = store()
        store.setSportType("running")
        store.loadNextPage()
        store.clearOnLogout()
        assertTrue(store.workouts.isEmpty())
        assertNull(store.meta)
        assertEquals(0, store.currentOffset)
        assertNull(store.currentSportType)
        assertFalse(store.hasMorePages)
    }

    private companion object {
        val newest: Instant = Instant.ofEpochSecond(1_790_000_000)
    }
}
