package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.util.hlJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a person tells the coach, written without overwriting what changed elsewhere. Cases of `CoachAboutMeConflictTests`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoachAboutMeConflictTests {
    @get:Rule
    val server = TestServer()

    private fun dto(token: String?, allergies: String = "") = Answer.data(
        """{"aboutMe":"Runner","conditions":"","allergies":"$allergies","coachFocus":"","pendingQuestions":[],"updatedAt":${token?.let { "\"$it\"" }},"maxChars":4000,"fieldMaxChars":500}""",
    )

    private fun bodies() = server.requests.filter { it.method == "PUT" }.map { hlJson.parseToJsonElement(checkNotNull(it.body).utf8()).jsonObject }

    private fun store() = CoachAboutMeStore(CoachAboutMeRepository(World(server).api))

    @Test
    fun `a save sends only the changed field, with the token of the last read`() = runBlocking {
        server.answer = { dto("T1") }
        val store = store()
        store.load()
        assertTrue(store.didLoad)
        store.conditions = " High blood pressure "
        assertTrue(store.hasChanges)
        store.save()
        assertEquals(setOf("conditions", "baseUpdatedAt"), bodies().single().keys)
        assertEquals("\"High blood pressure\"", bodies().single().getValue("conditions").toString())
        assertEquals(CoachAboutMeStore.SaveOutcome.saved, store.saveOutcome)
    }

    @Test
    fun `the very first write has no token, and nothing new is no request`() = runBlocking {
        server.answer = { dto(null) }
        val store = store()
        store.load()
        store.save()
        assertEquals(CoachAboutMeStore.SaveOutcome.saved, store.saveOutcome)
        assertTrue(bodies().isEmpty())
        store.coachFocus = "Sleep more"
        store.save()
        assertEquals(setOf("coachFocus"), bodies().single().keys)
    }

    @Test
    fun `a conflict is not sent again, the fresh state loads and the own change stays`() = runBlocking {
        var gets = 0
        server.answer = {
            when {
                it.method == "PUT" -> Answer.refusal(409, "about_me_conflict")
                gets++ == 0 -> dto("T0")
                else -> dto("T1", allergies = "Nuts")
            }
        }
        val store = store()
        store.load()
        store.conditions = "High blood pressure"
        store.save()
        assertEquals(1, bodies().size)
        assertEquals(CoachAboutMeStore.SaveOutcome.conflict, store.saveOutcome)
        assertEquals("High blood pressure", store.conditions)
        assertEquals("Nuts", store.allergies)
        assertTrue(store.hasChanges)
    }

    @Test
    fun `a failed read is no empty page`() = runBlocking {
        server.answer = { Answer.refusal(422, "down") }
        val store = store()
        store.load()
        assertTrue(store.loadFailed)
        assertFalse(store.didLoad)
    }
}
