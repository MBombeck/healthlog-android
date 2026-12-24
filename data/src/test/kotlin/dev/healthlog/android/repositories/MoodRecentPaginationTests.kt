package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.stores.MoodStore
import dev.healthlog.android.stores.WellbeingStoreTest
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Repositories/MoodRecentPaginationTests.swift. The request of the history is compared in `WellbeingReplayTest`. */
class MoodRecentPaginationTests : WellbeingStoreTest() {
    private fun page(ids: IntRange, total: Int) = Answer.data(
        ids.joinToString(",", """{"entries":[""", """],"meta":{"total":$total,"limit":500,"offset":0}}""") {
            """{"id":"mood-$it","mood":"GUT","tags":[],"moodLoggedAt":"2026-05-31T08:00:00.000Z","source":"MANUAL","note":null}"""
        },
    )

    private fun offsets() = server.requests.map { it.url.queryParameter("offset") }

    private val repo get() = MoodRepository(world.api, world.outbox)

    @Test
    fun paginatesAcrossPages() = onMain {
        server.answer = { if (it.url.queryParameter("offset") == "0") page(0..499, total = 712) else page(500..711, total = 712) }
        val entries = repo.recent(days = 400)
        assertEquals(712, entries.map { it.id }.toSet().size)
        assertEquals(listOf("0", "500"), offsets())
    }

    @Test
    fun singleShortPageStops() = onMain {
        server.answer = { page(0..36, total = 37) }
        assertEquals(37, repo.recent(days = 400).size)
        assertEquals(listOf("0"), offsets())
    }

    /** Two days in the wrong order are turned round, and an empty filter asks for everything. */
    @Test
    fun historyFilterReset() {
        val turned = MoodHistoryFilter(MoodHistoryPeriod.custom, customFrom = "2026-05-10", customTo = "2026-05-01", mood = ServerMoodLevel.great, source = MoodEntrySource.web)
            .query(limit = 25, offset = 50)
        assertEquals(listOf<Any?>("2026-05-01", "2026-05-10", 50), listOf(turned.from, turned.to, turned.offset))
        val empty = MoodHistoryFilter().query(limit = 25, offset = 0)
        for (value in listOf(empty.from, empty.to, empty.mood, empty.source)) assertNull(value)
    }

    @Test
    fun historyDateMatchingIsInclusive() {
        val query = MoodHistoryQuery(from = "2026-05-01", to = "2026-05-31")
        fun matches(at: String) = query.matches(MoodEntry(id = "a", recordedAt = Instant.parse(at), score = 3), Calendar(ZoneOffset.UTC))
        assertTrue(matches("2026-05-01T00:00:00Z"))
        assertTrue(matches("2026-05-31T23:59:59Z"))
        assertFalse(matches("2026-04-30T23:59:59Z"))
    }

    /** What the filter leaves over must not become what the analysis counts. */
    @Test
    fun filteredHistoryDoesNotMutateAnalyticsState() = onMain {
        val store = MoodStore(repo)
        server.answer = { page(1..3, total = 3) }
        store.load()
        val counted = store.entries
        server.answer = { page(9..9, total = 1) }
        assertEquals(listOf("mood-9"), store.history(MoodHistoryQuery(mood = ServerMoodLevel.good, source = MoodEntrySource.manual)).entries.map { it.id })
        assertEquals(counted, store.entries)
    }
}
