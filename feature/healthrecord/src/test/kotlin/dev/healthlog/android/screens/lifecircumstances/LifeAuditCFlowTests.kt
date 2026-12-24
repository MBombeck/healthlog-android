package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.lifecircumstances.AuditCInstrument
import dev.healthlog.android.repositories.LifeCircumstancesRepository
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.stores.auditC
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `LifeAuditCFlowTests.swift`: answering the questionnaire and removing entries. The sum and the verdict are the server's. */
class LifeAuditCFlowTests : HealthRecordTest() {
    private var world: HealthRecordWorld? = null

    @After
    fun close() {
        world?.close()
    }

    private fun onServer(prepare: (LifeServerStub) -> Unit = {}, body: suspend (LifeServerStub, LifeCircumstancesStore, AuditCModel) -> Unit) {
        val world = HealthRecordWorld().also { this.world = it }
        val server = LifeServerStub(world)
        prepare(server)
        onMain {
            val store = LifeCircumstancesStore(LifeCircumstancesRepository(world.container.api))
            store.load()
            body(server, store, AuditCModel())
        }
    }

    private fun posts(server: LifeServerStub) = server.requests.filter { it.method == "POST" && it.path == LifeServerStub.AUDIT_C }

    /** Opens the form and answers every question. */
    private fun answer(model: AuditCModel, store: LifeCircumstancesStore, points: List<Int>): AuditCInstrument {
        val instrument = checkNotNull(store.auditC?.instrument)
        model.open(instrument)
        points.forEachIndexed { index, value -> model.select(value, item = index) }
        assertTrue(model.isComplete)
        return instrument
    }

    @Test
    fun `the language sent is the one the server offered`() {
        for (offered in listOf("de", "en", "pl")) {
            onServer({ it.offeredLocale = offered }) { server, store, model ->
                assertTrue(model.submit(answer(model, store, listOf(1, 1, 1)), store))
                val body = posts(server).single().body
                assertEquals(offered, body.text("locale"))
                assertEquals("IOS", body.text("source"))
                assertEquals("[1,1,1]", body.getValue("items").toString())
                assertEquals("Europe/Berlin", body.text("tz"))
                assertEquals("2026-11-30T09:41:00.000Z", body.text("takenAt"))
                assertTrue(body.text("externalId").orEmpty().isNotEmpty())
            }
        }
    }

    @Test
    fun `after saving the page shows the sum and the verdict of the server`() = onServer { _, store, model ->
        assertNull(store.auditC?.latest)
        assertEquals(true, store.auditC?.offerDue)
        assertTrue(model.submit(answer(model, store, listOf(4, 1, 1)), store))
        assertFalse(model.isFormOpen)
        assertNull(model.submitError)
        val latest = checkNotNull(store.auditC?.latest)
        assertEquals(6, latest.totalScore)
        assertEquals(localized("life.auditC.result.above %lld", 4), AuditCResultBlock.verdict(latest))
        assertEquals(false, store.auditC?.offerDue)
        assertEquals(1, store.auditC?.history?.size)
    }

    @Test
    fun `an answer that was lost is sent again as the same entry`() = onServer { server, store, model ->
        val instrument = answer(model, store, listOf(1, 1, 1))
        server.losesAnswers = true
        assertFalse(model.submit(instrument, store, now = NOW.minusSeconds(30)))
        assertNotNull(model.submitError)
        assertTrue("the form and its answers stay", model.isFormOpen && model.answer(0) == 1)
        assertEquals("the server has it, only its answer was lost", 1, server.entries.size)
        server.losesAnswers = false
        assertTrue(model.submit(instrument, store))
        val sent = posts(server).map { it.body.text("externalId") to it.body.text("takenAt") }
        assertEquals("$sent", 1, sent.toSet().size)
        assertEquals("nothing new", 1, server.entries.size)
        assertEquals(3, store.auditC?.latest?.totalScore)
        assertNull(model.pending)
    }

    @Test
    fun `other answers after a failure are another entry`() = onServer { server, store, model ->
        val instrument = answer(model, store, listOf(1, 1, 1))
        server.override("POST ${LifeServerStub.AUDIT_C}", 503, "")
        assertFalse(model.submit(instrument, store))
        val first = model.pending?.externalId
        server.clearOverride("POST ${LifeServerStub.AUDIT_C}")
        model.select(4, item = 2)
        assertTrue(model.submit(instrument, store))
        assertNotEquals(first, posts(server).last().body.text("externalId"))
        assertEquals(6, store.auditC?.latest?.totalScore)
    }

    @Test
    fun `a refusal reads the page again, and another wording starts over`() = onServer { server, store, model ->
        val instrument = answer(model, store, listOf(1, 0, 0))
        // The language of the account was changed on the web in the meantime.
        server.offeredLocale = "en"
        assertFalse(model.submit(instrument, store))
        assertEquals(localized("life.auditC.error.invalid"), model.submitError)
        assertEquals("de", posts(server).first().body.text("locale"))
        assertEquals("en", store.auditC?.instrument?.locale)
        assertNull("answers to the old wording are gone", model.answer(0))
        assertNull(model.pending)
        assertTrue(model.submit(answer(model, store, listOf(1, 0, 0)), store))
        assertEquals("en", posts(server).last().body.text("locale"))
    }

    @Test
    fun `a time in the future is refused and the answers stay`() = onServer { _, store, model ->
        val instrument = answer(model, store, listOf(0, 0, 0))
        assertFalse(model.submit(instrument, store, now = NOW.plusSeconds(600)))
        assertEquals(localized("life.auditC.error.invalid"), model.submitError)
        assertEquals(0, model.answer(0))
    }

    @Test
    fun `too many entries have a sentence of their own`() = onServer { server, store, model ->
        val refusal = """{"data":null,"error":"Too many","meta":{"errorCode":"anamnesis.auditC.rateLimited","retryAt":"2099-01-01T00:00:00.000Z"}}"""
        server.override("POST ${LifeServerStub.AUDIT_C}", 429, refusal)
        assertFalse(model.submit(answer(model, store, listOf(4, 4, 4)), store))
        assertEquals(localized("life.auditC.error.rateLimited"), model.submitError)
        assertTrue(model.isFormOpen)
        assertEquals(4, model.answer(2))
        assertTrue(server.entries.isEmpty())
    }

    @Test
    fun `an entry can be removed, also one the server cannot open`() = onServer(
        prepare = {
            it.entries = listOf(
                LifeServerStub.Entry("sealed", "2026-10-01T08:00:00.000Z", listOf(4, 4, 4), "de", null, readable = false),
                LifeServerStub.Entry("old", "2025-01-01T08:00:00.000Z", listOf(1, 0, 0), "de", null),
            )
        },
    ) { server, store, model ->
        assertEquals("the newest that can be read", "old", store.auditC?.latest?.id)
        assertEquals(listOf("sealed", "old"), store.auditC?.history?.map { it.id })
        model.askRemoval("sealed")
        model.remove("sealed", store)
        assertTrue(server.requests.any { it.method == "DELETE" && it.path == "${LifeServerStub.AUDIT_C}/sealed" })
        assertEquals(listOf("old"), store.auditC?.history?.map { it.id })
        assertNull(model.confirmingRemovalID)
        assertNull(model.removeError)

        // Another device was faster.
        model.askRemoval("ghost")
        model.remove("ghost", store)
        assertNull(model.removeError)
        assertNull(model.confirmingRemovalID)

        server.override("DELETE ${LifeServerStub.AUDIT_C}/old", 422, """{"data":null,"error":"boom"}""")
        model.askRemoval("old")
        model.remove("old", store)
        assertEquals(localized("life.auditC.removeError"), model.removeError)
        assertEquals("old", model.confirmingRemovalID)
        assertEquals(listOf("old"), store.auditC?.history?.map { it.id })
    }

    @Test
    fun `cancelling forgets the answers and the entry that failed`() = onServer { server, store, model ->
        val instrument = answer(model, store, listOf(1, 1, 1))
        server.override("POST ${LifeServerStub.AUDIT_C}", 503, "")
        assertFalse(model.submit(instrument, store))
        assertNotNull(model.pending)
        model.cancel()
        assertFalse(model.isFormOpen)
        assertNull(model.answer(0))
        assertNull(model.pending)
        assertNull(model.submitError)
    }
}
