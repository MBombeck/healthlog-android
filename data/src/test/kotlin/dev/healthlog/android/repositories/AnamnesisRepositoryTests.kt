package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactProvenance
import dev.healthlog.android.models.AnamnesisFactState
import dev.healthlog.android.models.AnamnesisFactValue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `AnamnesisRepositoryTests.swift` */
class AnamnesisRepositoryTests : RecordRepositoryTest() {
    private fun revision(id: String, kind: String, value: String?, from: String, until: String? = null, by: String = "USER_REPORTED", superseded: String? = null): String {
        fun quoted(text: String?) = text?.let { "\"$it\"" }
        return """{"id":"$id","kind":"$kind","value":${quoted(value)},"unreadable":${value == null},"validFrom":"$from","validUntil":${quoted(until)},""" +
            """"provenance":"$by","supersededByRevisionId":${quoted(superseded)},"createdAt":"$from"}"""
    }

    private val smoking = revision("rev-smoke-2", "SMOKING_STATUS", "FORMER", "2026-05-02T09:00:00.000Z", by = "USER_CORRECTION")
    private val smokingBefore =
        revision("rev-smoke-1", "SMOKING_STATUS", "CURRENT", "2026-01-10T08:00:00.000Z", until = "2026-05-02T09:00:00.000Z", superseded = "rev-smoke-2")
    private val alcohol = revision("rev-alc-1", "ALCOHOL_PATTERN", null, "2026-03-01T08:00:00.000Z")
    private val facts =
        """{"current":{"SMOKING_STATUS":$smoking,"ALCOHOL_PATTERN":$alcohol,"SHIFT_SCHEDULE":null},"history":[$smoking,$smokingBefore,$alcohol]}"""
    private val created = Answer(201, """{"data":${revision("rev-shift-1", "SHIFT_SCHEDULE", "ROTATING", "2026-07-30T12:00:00.000Z")},"error":null}""")

    private val repository by lazy { AnamnesisRepository(World(server).api) }

    @Test
    fun `reading tells an answer, an unreadable one and none apart`() = runBlocking<Unit> {
        server.answer = { Answer.data(facts) }
        val payload = repository.facts()
        assertEquals(listOf("GET /api/anamnesis/facts"), server.asked)
        val recorded = payload.state(AnamnesisFactKind.smokingStatus) as AnamnesisFactState.Recorded
        assertEquals("rev-smoke-2", recorded.revision.id)
        assertEquals(AnamnesisFactValue.former, recorded.value)
        assertEquals(AnamnesisFactProvenance.userCorrection, recorded.revision.provenance)
        assertTrue(recorded.revision.isCurrent)
        val unreadable = payload.state(AnamnesisFactKind.alcoholPattern) as AnamnesisFactState.Unreadable
        assertNull(unreadable.revision.value)
        assertTrue(unreadable.revision.unreadable)
        assertEquals(AnamnesisFactState.NeverRecorded, payload.state(AnamnesisFactKind.shiftSchedule))
    }

    @Test
    fun `the history of a kind begins with the newest and names its successor`() = runBlocking<Unit> {
        server.answer = { Answer.data(facts) }
        val payload = repository.facts()
        val history = payload.history(AnamnesisFactKind.smokingStatus)
        assertEquals(listOf("rev-smoke-2", "rev-smoke-1"), history.map { it.id })
        assertNull(history.first().validUntil)
        assertEquals("rev-smoke-2", history.last().supersededByRevisionId)
        assertFalse(history.last().isCurrent)
        assertEquals(emptyList<Any>(), payload.history(AnamnesisFactKind.shiftSchedule))
        assertEquals(listOf(AnamnesisFactKind.smokingStatus, AnamnesisFactKind.alcoholPattern), payload.recordedKinds)
    }

    @Test
    fun `a kind from a newer server is left out of the history`() = runBlocking<Unit> {
        val known = revision("rev-smoke-1", "SMOKING_STATUS", "NEVER", "2026-01-01T00:00:00.000Z")
        val unknown = revision("rev-x", "CAFFEINE_INTAKE", "DAILY", "2026-01-01T00:00:00.000Z")
        server.answer = { Answer.data("""{"current":{"SMOKING_STATUS":null,"ALCOHOL_PATTERN":null,"SHIFT_SCHEDULE":null},"history":[$unknown,$known]}""") }
        assertEquals(listOf(AnamnesisFactKind.smokingStatus), repository.facts().history.map { it.kind })
    }

    @Test
    fun `an answer from a newer server is kept as it came`() = runBlocking<Unit> {
        val vaping = revision("r1", "SMOKING_STATUS", "VAPING_ONLY", "2026-01-01T00:00:00.000Z")
        server.answer = { Answer.data("""{"current":{"SMOKING_STATUS":$vaping,"ALCOHOL_PATTERN":null,"SHIFT_SCHEDULE":null},"history":[]}""") }
        val value = checkNotNull(repository.facts().state(AnamnesisFactKind.smokingStatus).value)
        assertEquals("VAPING_ONLY", value.rawValue)
        assertTrue(value.isUnknown)
    }

    @Test
    fun `the first answer names its kind and value and has a key`() = runBlocking<Unit> {
        server.answer = { created }
        val answered = repository.create(AnamnesisFactKind.shiftSchedule, AnamnesisFactValue.rotating)
        assertEquals("POST", server.requests.single().method)
        assertTrue(server.requests.single().headers["Idempotency-Key"].orEmpty().isNotEmpty())
        assertEquals(mapOf("kind" to "SHIFT_SCHEDULE", "value" to "ROTATING"), body().keys.associateWith { body().text(it) })
        assertEquals("rev-shift-1", answered.id)
        assertEquals(AnamnesisFactProvenance.userReported, answered.provenance)
    }

    @Test
    fun `an answer to another question never leaves the app`() = runBlocking<Unit> {
        server.answer = { created }
        assertEquals(AnamnesisFactFailure.InvalidValue, failure { repository.create(AnamnesisFactKind.smokingStatus, AnamnesisFactValue.rotating) })
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `another answer sends the value alone and gets the successor`() = runBlocking<Unit> {
        server.answer = { Answer.data(revision("rev-smoke-3", "SMOKING_STATUS", "NEVER", "2026-07-30T12:00:00.001Z", by = "USER_CORRECTION")) }
        val successor = repository.correct("rev-smoke-2", AnamnesisFactKind.smokingStatus, to = AnamnesisFactValue.never)
        assertEquals(listOf("PATCH /api/anamnesis/facts/rev-smoke-2"), server.asked)
        assertEquals("the id in the path is the token", mapOf("value" to "NEVER"), body().keys.associateWith { body().text(it) })
        assertEquals("rev-smoke-3", successor.id)
        assertEquals(AnamnesisFactProvenance.userCorrection, successor.provenance)
    }

    @Test
    fun `removing answers without a value`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"id":"rev-smoke-2","kind":"SMOKING_STATUS","removedAt":"2026-07-30T12:00:00.000Z"}""") }
        val removed = repository.remove("rev-smoke-2")
        assertEquals(listOf("DELETE /api/anamnesis/facts/rev-smoke-2"), server.asked)
        assertEquals("rev-smoke-2" to AnamnesisFactKind.smokingStatus, removed.id to removed.kind)
    }

    private suspend fun refused(answer: Answer, work: suspend () -> Unit): Throwable? {
        server.answer = { answer }
        return failure(work)
    }

    @Test
    fun `an answer that changed meanwhile is a conflict`() = runBlocking<Unit> {
        val refusal = Answer.refusal(409, "anamnesis.fact.conflict")
        assertEquals(AnamnesisFactFailure.Conflict, refused(refusal) { repository.correct("rev-1", AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never) })
    }

    @Test
    fun `a first answer where there is one already is named`() = runBlocking<Unit> {
        val refusal = Answer.refusal(409, "anamnesis.fact.currentExists")
        assertEquals(AnamnesisFactFailure.CurrentExists, refused(refusal) { repository.create(AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never) })
    }

    @Test
    fun `a value the server refuses is named`() = runBlocking<Unit> {
        val refusal = Answer.refusal(422, "anamnesis.fact.invalidValue")
        assertEquals(AnamnesisFactFailure.InvalidValue, refused(refusal) { repository.correct("rev-1", AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never) })
    }

    @Test
    fun `a revision that was replaced is stale and not missing`() = runBlocking<Unit> {
        val refusal = Answer(404, """{"data":null,"error":"Current profile fact not found"}""")
        assertEquals(AnamnesisFactFailure.StaleRevision, refused(refusal) { repository.correct("rev-dead", AnamnesisFactKind.smokingStatus, AnamnesisFactValue.never) })
    }

    @Test
    fun `the same request still running is named`() = runBlocking<Unit> {
        val refusal = Answer(
            409, """{"data":null,"error":{"message":"A request with this Idempotency-Key is already in progress"}}""", mapOf("X-Idempotent-Replay" to "false"),
        )
        assertEquals(AnamnesisFactFailure.RequestInFlight, refused(refusal) { repository.create(AnamnesisFactKind.shiftSchedule, AnamnesisFactValue.rotating) })
    }

    @Test
    fun `an answer the server repeats is a success`() = runBlocking<Unit> {
        server.answer = { created.copy(headers = mapOf("X-Idempotent-Replay" to "true")) }
        assertEquals("rev-shift-1", repository.create(AnamnesisFactKind.shiftSchedule, AnamnesisFactValue.rotating).id)
    }

    @Test
    fun `a broken server is none of the named failures`() = runBlocking<Unit> {
        val failure = refused(Answer(500, """{"data":null,"error":"down"}""")) { repository.facts() }
        assertTrue("$failure", failure is AnamnesisFactFailure.Other && !failure.requiresReload)
    }
}
