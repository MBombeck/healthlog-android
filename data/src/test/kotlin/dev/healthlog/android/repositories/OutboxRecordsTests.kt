package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.records.AllergyCategory
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.models.records.RecordPatchField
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

    @Test
    fun `an entry of the family history the server cannot take now waits`() = runBlocking<Unit> {
        server.answer = { Answer(503) }
        assertNotNull(failure { family.create(FamilyHistoryCreate(relationship = FamilyRelationship.mother, condition = "Diabetes")) })
        assertEquals(listOf(OutboxKind.createFamilyHistory), world.outbox.snapshot().map { it.kind })
    }
}
