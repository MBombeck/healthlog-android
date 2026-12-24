package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.repositories.CoachCadenceSuggestionsRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `CoachCadenceSuggestionsStoreTests.swift`: nothing is made without a yes, and a no stays a no. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoachCadenceSuggestionsStoreTests {
    @get:Rule
    val server = TestServer()
    private val defaults = InMemoryUserDefaults()
    private val weight = suggestion("weight_daily")
    private var reminderReads = 0

    @Before
    fun agree() {
        server.answer = { Answer.data("{}") }
    }

    private fun suggestion(cadenceId: String) =
        CoachCadenceSuggestion(id = cadenceId, cadenceId = cadenceId, measurementType = "WEIGHT", label = "coach.reminderSuggestion.cadence.weightDaily")

    private fun makeStore() =
        CoachCadenceSuggestionsStore(CoachCadenceSuggestionsRepository(World(server).api), reloadReminders = { reminderReads += 1 }, defaults = defaults)

    private fun CoachCadenceSuggestionsStore.shown() = suggestions.map { it.cadenceId }

    @Test
    fun `one card for one proposal`() {
        val store = makeStore()
        store.present(weight)
        store.present(weight)
        assertEquals(listOf("weight_daily"), store.shown())
        store.present(suggestion("bp_7_2_2"))
        assertEquals(listOf("weight_daily", "bp_7_2_2"), store.shown())
    }

    /** What the account says wins over the older switch of the phone, which wins over nothing at all. */
    @Test
    fun `who may switch the proposals off`() {
        val account = CoachCadenceSuggestionsDefaultsKeys.serverMirrorEnabled
        val phone = CoachCadenceSuggestionsDefaultsKeys.enabled
        val cases = listOf(
            emptyMap<String, Boolean>() to true, mapOf(phone to false) to false, mapOf(phone to true, account to false) to false,
            mapOf(phone to false, account to true) to true,
        )
        for ((switches, shows) in cases) {
            listOf(account, phone).forEach { defaults.set(switches[it], forKey = it) }
            val store = makeStore()
            store.present(weight)
            assertEquals("$switches", shows, store.suggestions.isNotEmpty())
        }
    }

    @Test
    fun `a yes is told to the server, which makes the reminder`() = runBlocking {
        val store = makeStore()
        store.present(weight)
        assertTrue(store.accept(weight))
        assertEquals(1, server.requests.size)
        assertEquals(1, reminderReads)
        assertEquals(emptyList<String>(), store.shown())
    }

    @Test
    fun `a yes that did not arrive brings the card back`() = runBlocking {
        server.answer = { Answer(400, """{"data":null,"error":"no"}""") }
        val store = makeStore()
        store.present(weight)
        assertFalse(store.accept(weight))
        assertEquals(listOf("weight_daily"), store.shown())
        assertEquals(0, reminderReads)
    }

    @Test
    fun `a no holds over a start, also when the server did not hear it`() = runBlocking {
        for (heard in listOf(true, false)) {
            server.answer = { if (heard) Answer.data("{}") else Answer(400, """{"data":null,"error":"no"}""") }
            val proposal = suggestion("proposal-$heard")
            val store = makeStore()
            store.present(proposal)
            assertEquals(heard, store.dismiss(proposal))
            store.present(proposal)
            assertEquals(emptyList<String>(), store.shown())
            val again = makeStore()
            again.present(proposal)
            assertEquals(emptyList<String>(), again.shown())
        }
    }

    @Test
    fun `the cards go with the account`() {
        val store = makeStore()
        store.present(weight)
        store.clearOnLogout()
        assertEquals(emptyList<String>(), store.shown())
    }
}
