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
