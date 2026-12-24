package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.AllergyStatus
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.FamilyHistoryRepository
import dev.healthlog.android.repositories.OutboxKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `RecordsStoreOfflineTests.swift`: what waits in the queue is saved for the person, and it waits once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordsStoreOfflineTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private val world by lazy { World(server) }

    @Before
    fun takeNothing() {
        server.answer = { Answer(503, "{}") }
    }

    private suspend fun assertWaiting(kind: OutboxKind) = assertEquals(listOf(kind), world.outbox.snapshot().map { it.kind })

    @Test
    fun `an allergy written without a server is in the list and waits once`() = main.run {
        val store = AllergiesStore(AllergiesRepository(world.api, world.outbox))
        assertNotNull(store.create(AllergyCreate(substance = "Penicillin")))
        assertNull(store.lastError)
        assertEquals(listOf("Penicillin"), store.records.map { it.substance })
        assertWaiting(OutboxKind.createAllergy)
    }

    @Test
    fun `a change of an allergy without a server is saved and waits once`() = main.run {
        val store = AllergiesStore(AllergiesRepository(world.api, world.outbox))
        assertTrue(store.update("allergy-1", AllergyPatch(status = RecordPatchField.Set(AllergyStatus.resolved))))
        assertNull(store.lastError)
        assertWaiting(OutboxKind.updateAllergy)
    }

    private val stamps = """"createdAt":"2026-11-01T08:00:00.000Z","updatedAt":"2026-11-01T08:00:00.000Z""""

    /** Both lists with one record each, and a server that deletes. */
    private suspend fun lists(undo: UndoCoordinator): Pair<AllergiesStore, FamilyHistoryStore> {
        server.answer = {
            when {
                it.method == "DELETE" -> Answer.data("""{"deleted":true}""")
                it.url.encodedPath == "/api/allergies" ->
                    Answer.data("""[{"id":"a","substance":"Penicillin","category":"MEDICATION","type":"ALLERGY","status":"ACTIVE",$stamps}]""")
                else -> Answer.data("""[{"id":"f","relationship":"MOTHER","condition":"Hypertension",$stamps}]""")
            }
        }
        val allergies = AllergiesStore(AllergiesRepository(world.api, world.outbox), undo)
        val family = FamilyHistoryStore(FamilyHistoryRepository(world.api, world.outbox), undo)
        allergies.load()
        family.load()
        return allergies to family
    }

    private fun deletions() = server.asked.filter { it.startsWith("DELETE") }

    private suspend fun until(what: String, holds: suspend () -> Boolean) = assertNotNull(
        what,
        withTimeoutOrNull(10_000) {
            while (!holds()) delay(20)
            true
        },
    )

    /** Closing the app within the seconds of "Undo" must not bring the record back. */
    @Test
    fun `a deletion is in the queue before its undo has passed`() = main.run {
        val (allergies, family) = lists(UndoCoordinator())
        allergies.delete(allergies.records.single(), undoMessage = "removed")
        family.delete(family.records.single(), undoMessage = "removed")
        until("both wait") { world.outbox.snapshot().map { it.kind }.toSet() == setOf(OutboxKind.deleteAllergy, OutboxKind.deleteFamilyHistory) }
        assertEquals("nothing is sent yet", emptyList<String>(), deletions())
    }

    @Test
    fun `taken back it leaves neither a request nor a row in the queue`() = main.run {
        val undo = UndoCoordinator()
        val (allergies, _) = lists(undo)
        allergies.delete(allergies.records.single(), undoMessage = "removed")
        until("it waits") { world.outbox.snapshot().isNotEmpty() }
        undo.performUndo()
        assertEquals(listOf("a"), allergies.records.map { it.id })
        until("the queue is empty") { world.outbox.snapshot().isEmpty() }
        assertEquals(emptyList<String>(), deletions())
    }

    /** The notice stands longer for somebody who hears it. Until it goes, "Undo" has to mean something. */
    @Test
    fun `a deletion waits as long as its undo stands`() = main.run {
        val undo = UndoCoordinator(readingTime = { it + 2 })
        val (allergies, family) = lists(undo)
        family.delete(family.records.single(), undoMessage = "removed")
        allergies.delete(allergies.records.single(), undoMessage = "removed")
        delay(6_000)
        assertEquals("the notice still stands", "removed", undo.current?.message)
        assertEquals(emptyList<String>(), deletions())
        until("both are sent") { deletions().toSet() == setOf("DELETE /api/allergies/a", "DELETE /api/family-history/f") }
        until("the queue is empty") { world.outbox.snapshot().isEmpty() }
    }

    @Test
    fun `an entry of the family history written without a server is in the list and waits once`() = main.run {
        val store = FamilyHistoryStore(FamilyHistoryRepository(world.api, world.outbox))
        assertNotNull(store.create(FamilyHistoryCreate(relationship = FamilyRelationship.mother, condition = "Diabetes")))
        assertNull(store.lastError)
        assertEquals(listOf("Diabetes"), store.records.map { it.condition })
        assertWaiting(OutboxKind.createFamilyHistory)
    }

    @Test
    fun `a change of the family history without a server is saved and waits once`() = main.run {
        val store = FamilyHistoryStore(FamilyHistoryRepository(world.api, world.outbox))
        assertTrue(store.update("fh-1", FamilyHistoryPatch(condition = RecordPatchField.Set("Hypertension"))))
        assertNull(store.lastError)
        assertWaiting(OutboxKind.updateFamilyHistory)
    }
}
