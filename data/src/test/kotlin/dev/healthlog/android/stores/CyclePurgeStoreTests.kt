package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the page with "Delete all cycle data" is told. */
class CyclePurgeStoreTests : WellbeingStoreTest() {
    private var answer = Answer(503)

    @Before
    fun prepare() {
        UserDefaults.standard = InMemoryUserDefaults()
        answerCycle { method, path -> if (method == "DELETE" && path == "/api/cycle/all") answer else Answer(404) }
    }

    @Test
    fun `it is asked for and confirmed also while the tracking is off`() = onMain {
        answer = Answer.data("""{"purged":true,"dayLogs":3}""")
        val store = cycleStore(isOn = false)
        assertTrue(store.purgeAll())
        assertEquals(CyclePurgeState.Done, store.purgeState)
        assertFalse(store.isPurgeUnsettled)
        assertEquals(listOf("DELETE /api/cycle/all"), server.asked)
        store.showPurge()
        assertEquals("the page was opened again", CyclePurgeState.Idle, store.purgeState)
    }

    @Test
    fun `a refusal is said in the words of the server and leaves what is shown`() = onMain {
        val store = cycleStore()
        store.load()
        val refusals = listOf(Answer.refusal(422, "other", "Not now") to "Not now", Answer.refusal(403, "cycle.disabled") to localized("feature_disabled.title"))
        for ((refusal, words) in refusals) {
            answer = refusal
            assertFalse(store.purgeAll())
            assertEquals(CyclePurgeState.Failed(words), store.purgeState)
            assertFalse(store.isPurgeUnsettled)
            assertTrue(store.cycles.isNotEmpty())
        }
    }

    @Test
    fun `without an answer nothing old is shown, and the person is asked until it is settled`() = onMain {
        val store = cycleStore()
        store.load()
        server.answer = { Answer(503) }
        assertFalse(store.purgeAll())
        assertTrue(store.isPurgeUnsettled)
        assertNull(store.calendar)
        assertTrue(store.cycles.isEmpty())

        // The next start of the app knows it too.
        val next = cycleStore()
        next.showPurge()
        assertTrue(next.isPurgeUnsettled)
        next.keepWaitingEntries()
        assertFalse(next.isPurgeUnsettled)
        val last = cycleStore()
        last.showPurge()
        assertFalse(last.isPurgeUnsettled)
    }
}
