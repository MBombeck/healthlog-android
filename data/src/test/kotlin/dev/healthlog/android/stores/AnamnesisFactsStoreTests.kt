package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactState
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.repositories.AnamnesisRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `AnamnesisFactsStoreTests.swift`: no answer is never "none", and each refusal has its own way on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnamnesisFactsStoreTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private fun revision(id: String, kind: String, value: String?) =
        """{"id":"$id","kind":"$kind","value":${value?.let { "\"$it\"" }},"unreadable":${value == null},"validFrom":"2026-07-30T12:00:00.000Z","validUntil":null,"provenance":"USER_REPORTED","supersededByRevisionId":null,"createdAt":"2026-07-30T12:00:00.000Z"}"""

    private fun facts(kind: String, row: String) = Answer.data("""{"current":{"$kind":$row},"history":[$row]}""")
    private val nothing = Answer.data("""{"current":{"SMOKING_STATUS":null,"ALCOHOL_PATTERN":null,"SHIFT_SCHEDULE":null},"history":[]}""")

    /** Reads answer [before] until something was written, then [after]. A write is answered by [write]. */
    private fun onStore(before: Answer, after: Answer = before, write: Answer = nothing, body: suspend (AnamnesisFactsStore) -> Unit) {
        var isWritten = false
        server.requests.clear()
        server.answer = {
            if (it.method == "GET") {
                if (isWritten) after else before
            } else {
                isWritten = true
                write
            }
        }
        val store = AnamnesisFactsStore(AnamnesisRepository(World(server).api))
        main.run {
            store.load()
            body(store)
        }
    }

    private val methods: List<String?> get() = server.requests.map { it.method }

    @Test
    fun `an empty answer is never recorded, not none`() = onStore(nothing) { store ->
        assertTrue(store.didLoad && store.isEmpty)
        assertFalse(store.loadFailed)
        for (kind in AnamnesisFactKind.entries) {
            assertEquals(AnamnesisFactState.NeverRecorded, store.state(kind))
            assertNull(store.state(kind).value)
        }
    }

    @Test
    fun `an explicit none is an answer`() = onStore(facts("ALCOHOL_PATTERN", revision("rev-alc", "ALCOHOL_PATTERN", "NONE"))) { store ->
        assertEquals(AnamnesisFactValue.declaredNone, store.state(AnamnesisFactKind.alcoholPattern).value)
        assertTrue(store.state(AnamnesisFactKind.alcoholPattern).isRecorded)
        assertFalse(store.state(AnamnesisFactKind.smokingStatus).isRecorded)
        assertNotEquals(store.state(AnamnesisFactKind.alcoholPattern), store.state(AnamnesisFactKind.smokingStatus))
    }

    @Test
    fun `a read that failed says so`() = onStore(Answer(500, """{"data":null,"error":"x"}""")) { store ->
        assertTrue(store.loadFailed && store.didLoad)
        assertNotNull(store.loadError)
    }

    @Test
    fun `a first answer is created`() = onStore(
        nothing, after = facts("SMOKING_STATUS", revision("rev-1", "SMOKING_STATUS", "NEVER")), write = Answer.data(revision("rev-1", "SMOKING_STATUS", "NEVER")),
    ) { store ->
        store.setValue(AnamnesisFactValue.never, AnamnesisFactKind.smokingStatus)
        assertEquals(listOf("GET", "POST", "GET"), methods)
        assertEquals(AnamnesisFactValue.never, store.state(AnamnesisFactKind.smokingStatus).value)
        assertNull(store.writeError)
        assertNull(store.pendingKind)
    }

    @Test
    fun `another answer corrects the current revision by its id`() = onStore(
        facts("SMOKING_STATUS", revision("rev-1", "SMOKING_STATUS", "CURRENT")), after = facts("SMOKING_STATUS", revision("rev-2", "SMOKING_STATUS", "FORMER")),
        write = Answer.data(revision("rev-2", "SMOKING_STATUS", "FORMER")),
    ) { store ->
        store.setValue(AnamnesisFactValue.former, AnamnesisFactKind.smokingStatus)
        assertTrue("${server.asked}", "PATCH /api/anamnesis/facts/rev-1" in server.asked)
        assertEquals("rev-2", store.state(AnamnesisFactKind.smokingStatus).revision?.id)
    }

    @Test
    fun `an answer nobody can read is corrected, not created`() = onStore(
        facts("ALCOHOL_PATTERN", revision("rev-1", "ALCOHOL_PATTERN", null)), write = Answer.data(revision("rev-2", "ALCOHOL_PATTERN", "WEEKLY")),
    ) { store ->
        assertTrue(store.state(AnamnesisFactKind.alcoholPattern) is AnamnesisFactState.Unreadable)
        store.setValue(AnamnesisFactValue.weekly, AnamnesisFactKind.alcoholPattern)
        assertEquals(listOf("GET", "PATCH", "GET"), methods)
    }

    @Test
    fun `an answer can be taken back`() = onStore(
        facts("SMOKING_STATUS", revision("rev-1", "SMOKING_STATUS", "CURRENT")), after = nothing,
        write = Answer.data("""{"id":"rev-1","kind":"SMOKING_STATUS","removedAt":"2026-07-30T13:00:00.000Z"}"""),
    ) { store ->
        store.removeCurrent(AnamnesisFactKind.smokingStatus)
        assertEquals(listOf("GET", "DELETE", "GET"), methods)
        assertEquals(AnamnesisFactState.NeverRecorded, store.state(AnamnesisFactKind.smokingStatus))
    }

    @Test
    fun `each refusal has its own sentence, and reads again where that helps`() {
        val refusals = listOf(
            Answer.refusal(409, "anamnesis.fact.conflict") to AnamnesisFactFailure.Conflict,
            Answer.refusal(409, "anamnesis.fact.currentExists") to AnamnesisFactFailure.CurrentExists,
            Answer.refusal(422, "anamnesis.fact.invalidValue") to AnamnesisFactFailure.InvalidValue,
            Answer(404, """{"data":null,"error":"nope"}""") to AnamnesisFactFailure.StaleRevision,
        )
        for ((answer, failure) in refusals) {
            onStore(facts("SMOKING_STATUS", revision("rev-1", "SMOKING_STATUS", "CURRENT")), write = answer) { store ->
                store.setValue(AnamnesisFactValue.never, AnamnesisFactKind.smokingStatus)
                assertEquals(failure.userFacingDescription, store.writeError)
                assertEquals("$failure", if (failure.requiresReload) 2 else 1, methods.count { it == "GET" })
                assertEquals("what was there stays", AnamnesisFactValue.current, store.state(AnamnesisFactKind.smokingStatus).value)
                assertNull(store.pendingKind)
            }
        }
    }
}
