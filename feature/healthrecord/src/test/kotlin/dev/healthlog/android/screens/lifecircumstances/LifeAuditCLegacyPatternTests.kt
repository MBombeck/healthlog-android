package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.repositories.LifeCircumstancesRepository
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `LifeAuditCLegacyPatternTests.swift`: the one answer about alcohol from before the questionnaire. It is shown and can be removed, nothing else. */
class LifeAuditCLegacyPatternTests : HealthRecordTest() {
    private var world: HealthRecordWorld? = null

    @After
    fun close() {
        world?.close()
    }

    private fun onServer(value: String?, prepare: (LifeServerStub) -> Unit = {}, body: suspend (LifeServerStub, LifeCircumstancesStore) -> Unit) {
        val world = HealthRecordWorld().also { this.world = it }
        val server = LifeServerStub(world)
        if (value != null) server.seed("ALCOHOL_PATTERN", "\"$value\"", "fact-alcohol")
        prepare(server)
        onMain {
            val store = LifeCircumstancesStore(LifeCircumstancesRepository(world.container.api))
            store.load()
            body(server, store)
        }
    }

    private fun asked(server: LifeServerStub) = server.requests.map { "${it.method} ${it.path}" }

    @Test
    fun `an earlier answer stands under its own name and can be removed`() = onServer("WEEKLY") { server, store ->
        val earlier = checkNotNull(store.legacyAlcohol)
        assertEquals("fact-alcohol" to AnamnesisFactValue.weekly, earlier.id to earlier.value)
        assertEquals(localized("anamnesis.value.ALCOHOL_PATTERN.WEEKLY"), AuditCLegacyRow.valueLabel(earlier))
        val model = AuditCModel()
        model.askLegacyRemoval()
        assertTrue(model.isConfirmingLegacyRemoval)
        model.removeLegacy(store)
        assertTrue("DELETE /api/anamnesis/facts/fact-alcohol" in asked(server))
        assertNull(store.legacyAlcohol)
        assertFalse(model.isConfirmingLegacyRemoval)
        assertNull(model.legacyRemoveError)
    }

    @Test
    fun `without an earlier answer there is no line`() = onServer(value = null) { _, store ->
        assertNotNull(store.payload)
        assertNull(store.legacyAlcohol)
    }

    @Test
    fun `an answer this app cannot name is not shown`() = onServer("BINGE_WEEKENDS") { _, store -> assertNull(store.legacyAlcohol) }

    @Test
    fun `a server without the questionnaire is not asked`() = onServer("WEEKLY", { it.offersAuditC = false }) { server, store ->
        assertNotNull(store.payload)
        assertNull(store.payload?.auditC)
        assertNull(store.legacyAlcohol)
        assertFalse("GET /api/anamnesis/facts" in asked(server))
    }

    @Test
    fun `an answer that cannot be read leaves the page as it is`() = onServer(
        "WEEKLY", { it.override("GET /api/anamnesis/facts", 500, """{"data":null,"error":"boom"}""") },
    ) { _, store ->
        assertEquals(LifeCircumstancesStore.Phase.Loaded, store.phase)
        assertNull(store.legacyAlcohol)
    }

    @Test
    fun `a removal the server refuses stays open and says so`() = onServer("OCCASIONAL") { server, store ->
        assertNotNull(store.legacyAlcohol)
        server.override("DELETE /api/anamnesis/facts/fact-alcohol", 500, """{"data":null,"error":"boom"}""")
        val model = AuditCModel()
        model.askLegacyRemoval()
        model.removeLegacy(store)
        assertTrue(model.isConfirmingLegacyRemoval)
        assertEquals(localized("life.auditC.legacy.removeError"), model.legacyRemoveError)
        assertNotNull(store.legacyAlcohol)
    }
}
