package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a page may keep what it has, and when it has to ask again. */
class WellbeingFreshnessTests : WellbeingStoreTest() {
    private fun check(id: String) =
        """{"id":"$id","instrument":"PHQ9","locale":"de","version":"1","totalScore":8,"severityBand":"mild","item9Flagged":false,"crisisShownAt":null,
            "takenAt":"2026-11-30T08:00:00.000Z","createdAt":"2026-11-30T08:00:00.000Z"}"""

    /** The check-in was made in the browser, on the same server. */
    @Test
    fun aCheckInMadeElsewhereIsReadAtOnce() = onMain {
        var rows = check("old")
        server.answer = { Answer.data("""{"assessments":[$rows]}""") }
        val store = MentalHealthStore(MentalHealthRepository(world.api, world.outbox, cache()), QuestionnaireWordingRepository(world.api))
        store.load()
        rows = check("new") + "," + rows
        // Within a minute the kept answer stands.
        store.load()
        assertEquals(listOf("old"), store.history.map { it.id })
        store.reload()
        assertEquals(listOf("new", "old"), store.history.map { it.id })
        assertEquals(2, server.asked.size)
    }

    @Test
    fun noEntriesIsAnAnswerOfTheServer() = onMain {
        var down = true
        server.answer = { if (down) Answer.refusal(422, "mood") else Answer.data("""{"entries":[],"meta":{"total":0}}""") }
        val store = MoodStore(MoodRepository(world.api, world.outbox))
        assertFalse(store.didLoad)
        store.load()
        assertFalse(store.didLoad)
        assertNotNull(store.error)
        down = false
        store.load()
        assertTrue(store.didLoad)
    }
}
