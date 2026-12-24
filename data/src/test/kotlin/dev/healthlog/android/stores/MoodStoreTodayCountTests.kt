package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MoodRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Transferred from HealthLogTests/Stores/MoodStoreTodayCountTests.swift. Today is Monday, 30 November, in Berlin. */
class MoodStoreTodayCountTests : WellbeingStoreTest() {
    private fun <T> read(vararg moments: String, value: (MoodStore) -> T): T {
        val read = mutableListOf<T>()
        onMain {
            server.answer = {
                Answer.data(
                    moments.withIndex().joinToString(",", """{"entries":[""", """],"meta":{"total":${moments.size},"limit":500,"offset":0}}""") { (index, at) ->
                        """{"id":"mood-$index","mood":"GUT","tags":[],"moodLoggedAt":"$at","source":"MANUAL","note":null}"""
                    },
                )
            }
            val store = MoodStore(MoodRepository(world.api, world.outbox))
            store.load()
            assertEquals(moments.size, store.totalCount)
            read += value(store)
        }
        return read.single()
    }

    private fun counted(vararg moments: String) = read(*moments) { it.todayCount() }

    /** Half past midnight in Berlin is still yesterday in UTC, and today all the same. */
    @Test
    fun countsTodayOnly() = assertEquals(3, counted("2026-11-30T09:00:00.000Z", "2026-11-30T07:00:00.000Z", "2026-11-29T23:30:00.000Z", "2026-11-29T22:30:00.000Z"))

    @Test
    fun zeroWhenNoneToday() = assertEquals(0, counted("2026-11-28T09:41:00.000Z"))

    /** The accessors of MoodScreenStateTests.swift: the entry of today or none, and the newest first whatever the order they came in. */
    @Test
    fun todayEntryAndRecents() {
        val shuffled = arrayOf("2026-11-20T09:41:00.000Z", "2026-11-30T09:00:00.000Z", "2026-11-29T09:41:00.000Z")
        assertEquals("mood-1", read(*shuffled) { it.todayEntry()?.id })
        assertNull(read("2026-11-29T09:41:00.000Z") { it.todayEntry() })
        assertEquals(listOf("mood-1", "mood-2"), read(*shuffled) { store -> store.recents(limit = 2).map { it.id } })
        assertEquals(0, read(*shuffled) { it.recents(limit = -5).size })
    }
}
