package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.records.AllergyCategory
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.models.records.RecordPatchField
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** `OutboxRecordsTests.swift` */
class OutboxRecordsTests : RecordRepositoryTest() {
    private val world by lazy { World(server) }
    private val allergies by lazy { AllergiesRepository(world.api, world.outbox) }
    private val family by lazy { FamilyHistoryRepository(world.api, world.outbox) }
    private val penicillin = Answer.data(
        """{"id":"srv-a-1","substance":"Penicillin","category":"MEDICATION","type":"ALLERGY","severity":"SEVERE","status":"ACTIVE","onsetAt":null,"reaction":null,"note":null,""" +
            """"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}""",
    )

    private suspend inline fun <reified Payload> replay(kind: OutboxKind, payload: Payload, key: String, answer: Answer) {
        world.outbox.enqueue(OutboxQueue.Operation(kind = kind, payload = OutboxQueue.Payloads.encode(payload), idempotencyKey = key))
        server.answer = { answer }
        OutboxReplayService(
            outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), allergiesRepo = allergies, familyHistoryRepo = family,
            currentUserProvider = { "hermetic-user" }, pause = {},
        ).runOnce()
        assertEquals(0, world.outbox.pendingCount())
        val sent = server.requests.single()
        // As on iOS a deletion has none: twice is as good as once.
        assertEquals(key.takeIf { sent.method != "DELETE" }, sent.headers["Idempotency-Key"])
    }

    @Test
    fun `an allergy the server cannot take now waits`() = runBlocking<Unit> {
        server.answer = { Answer(503) }
        assertNotNull(failure { allergies.create(AllergyCreate(substance = "Penicillin", category = AllergyCategory.medication)) })
        assertEquals(listOf(OutboxKind.createAllergy), world.outbox.snapshot().map { it.kind })
    }

    @Test
    fun `a waiting allergy goes out under its own key`() = runBlocking<Unit> {
        replay(OutboxKind.createAllergy, RecordsPayloads.CreateAllergy(AllergyCreate(substance = "Penicillin")), "key-createallergy-1", penicillin)
        assertEquals(listOf("POST /api/allergies"), server.asked)
    }

    @Test
    fun `a waiting change still tells cleared and unchanged apart`() = runBlocking<Unit> {
        replay(OutboxKind.updateAllergy, RecordsPayloads.UpdateAllergy(id = "srv-a-1", patch = AllergyPatch(note = RecordPatchField.Clear)), "key-up-1", penicillin)
        assertEquals(listOf("PATCH /api/allergies/srv-a-1"), server.asked)
        assertEquals(mapOf("note" to JsonNull), body().toMap())
    }

    @Test
    fun `a waiting delete goes out`() = runBlocking<Unit> {
        replay(OutboxKind.deleteFamilyHistory, RecordsPayloads.DeleteFamilyHistory(id = "srv-f-2"), "key-delfam-1", Answer.data("""{"deleted":true}"""))
        assertEquals(listOf("DELETE /api/family-history/srv-f-2"), server.asked)
    }

    /** A proxy answers while the server starts anew. Ticked off then, the entry would be back with the next list. */
    @Test
    fun `a waiting delete waits on until the server itself has answered`() = runBlocking<Unit> {
        var now = Instant.now()
        val told = mutableListOf<OutboxDiscardNotice>()
        val replay = OutboxReplayService(
            outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), allergiesRepo = allergies, familyHistoryRepo = family,
            currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {},
        )
        replay.attachDiscardSink { told += it }
        world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.deleteFamilyHistory, payload = OutboxQueue.Payloads.encode(RecordsPayloads.DeleteFamilyHistory(id = "srv-f-2"))))
        for (answer in listOf(Answer(404, "<html>404 page not found</html>"), Answer(403, "Forbidden"), Answer(502, "<html>Bad Gateway</html>"))) {
            server.answer = { answer }
            server.requests.clear()
            replay.runOnce()
            now = now.plusSeconds(3600)
            assertEquals("$answer", listOf("DELETE /api/family-history/srv-f-2"), server.asked.distinct())
            assertEquals("$answer", listOf(OutboxKind.deleteFamilyHistory), world.outbox.snapshot().map { it.kind })
            assertEquals("$answer", emptyList<OutboxDiscardNotice>(), told)
        }
        server.answer = { Answer.refusal(404, "http.not_found") }
        replay.runOnce()
        assertEquals("gone is what was wanted", 0, world.outbox.pendingCount())
    }

    @Test
    fun `an entry of the family history the server cannot take now waits`() = runBlocking<Unit> {
        server.answer = { Answer(503) }
        assertNotNull(failure { family.create(FamilyHistoryCreate(relationship = FamilyRelationship.mother, condition = "Diabetes")) })
        assertEquals(listOf(OutboxKind.createFamilyHistory), world.outbox.snapshot().map { it.kind })
    }
}
