package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.McpTokenScope
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.repositories.McpRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.repositories.ShareLinkError
import dev.healthlog.android.repositories.ShareLinkRepository
import dev.healthlog.android.util.localized
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `ShareLinkStoreSelectionTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShareLinkStoreSelectionTests {
    @get:Rule
    val server = TestServer()
    private val store by lazy { World(server).let { ShareLinkStore(ShareLinkRepository(it.api), ServerCapabilitiesRepository(it.api)) } }

    /** An older server names neither the leaves nor whether they have to be chosen anew. */
    private fun link(id: String, active: Boolean, needsReselection: Boolean?): String {
        val newer = needsReselection?.let { ""","resourceTypes":[],"allowFhirApi":false,"needsReselection":$it""" }.orEmpty()
        return """
            {"id":"$id","label":"Practice","rangeStart":"2026-06-01T00:00:00Z","rangeEnd":null,"expiresAt":"2026-09-01T00:00:00Z",
             "createdAt":"2026-07-05T00:00:00Z","revokedAt":null,"lastAccessAt":null,"accessCount":0,"active":$active$newer}
        """
    }

    @Test
    fun retiredLinkSurfaces() = runBlocking {
        val links = listOf(link("dead", active = false, needsReselection = true), link("live", active = true, needsReselection = false))
        server.answer = { Answer.data("""{"shareLinks":$links}""") }
        store.load()
        assertEquals(listOf("dead", "live"), store.links.map { it.id })
        assertEquals(listOf("dead"), store.retiredLinks.map { it.id })
        assertEquals(listOf("live"), store.activeLinks.map { it.id })
        assertNull(store.error)
    }

    @Test
    fun noRetiredLinksWhenServerSendsNone() = runBlocking {
        server.answer = { Answer.data("""{"shareLinks":[${link("live", active = true, needsReselection = null)}]}""") }
        store.load()
        assertEquals(listOf("live"), store.links.map { it.id })
        assertEquals(0, store.retiredLinks.size)
    }

    @Test
    fun forbiddenLeafSurfacesReadableCopy() = runBlocking {
        server.answer = { Answer(422, """{"data":null,"error":"share-link.selection.forbidden_leaf"}""") }
        val body = CreateShareLinkBody(
            label = "Practice", rangeStart = "2026-03-01T00:00:00Z", rangeEnd = null, expiresAt = "2026-09-01T00:00:00Z",
            selection = ReportSelection(leaves = listOf("INSURANCE")),
        )
        assertFalse(store.create(body))
        assertEquals(ShareLinkError.ForbiddenLeaf.userFacingDescription, store.error)
        assertFalse("a code is no sentence", store.error.orEmpty().contains("forbidden_leaf"))
    }

    @Test
    fun vocabularyComesFromCapabilitiesMinusForbidden() = runBlocking {
        server.answer = {
            Answer.data(
                """{"share":{"supported":true,"selectionVersion":2,"groups":[],"leaves":["WEIGHT","PATIENT_IDENTITY","INSURANCE","LAB_RESULTS"]}}""",
            )
        }
        store.loadSelectionVocabulary()
        assertTrue(store.hasSelectionVocabulary)
        assertEquals(listOf("WEIGHT", "PATIENT_IDENTITY", "LAB_RESULTS"), store.offeredLeaves)
        assertTrue("INSURANCE" in store.leafVocabulary)
    }

    @Test
    fun vocabularyFailureDegradesHonestly() = runBlocking {
        server.answer = { Answer(500, """{"data":null,"error":"boom"}""") }
        store.loadSelectionVocabulary()
        assertFalse(store.hasSelectionVocabulary)
        assertEquals(emptyList<String>(), store.offeredLeaves)
        assertEquals(emptySet<String>(), store.leafVocabulary)
        assertNull(store.error)
    }

    @Test
    fun staleSelectionVersionIsUnusable() = runBlocking {
        server.answer = { Answer.data("""{"share":{"supported":true,"selectionVersion":1,"leaves":["WEIGHT"]}}""") }
        store.loadSelectionVocabulary()
        assertFalse(store.hasSelectionVocabulary)
    }

    @Test
    fun `an unclear answer sends no second link, and the list shows what is there`() = runBlocking {
        val body = CreateShareLinkBody(
            label = "Practice", rangeStart = "2026-03-01T00:00:00Z", rangeEnd = null, expiresAt = "2026-09-01T00:00:00Z",
            selection = ReportSelection(leaves = listOf("WEIGHT")),
        )
        for (answer in listOf(Answer(500), Answer(503, headers = mapOf("Retry-After" to "0")), Answer(502, "<html>Bad Gateway</html>"), Answer(200, "<html>sign in</html>"))) {
            server.requests.clear()
            server.answer = { if (it.method == "POST") answer else Answer.data("""{"shareLinks":[${link("new", active = true, needsReselection = false)}]}""") }
            assertFalse("$answer", store.create(body))
            assertEquals("$answer", listOf("POST /api/share-links", "GET /api/share-links"), server.asked)
            assertEquals(listOf("new"), store.links.map { it.id })
            assertEquals(localized("shareLink.error.maybeCreated"), store.error)
        }
        server.requests.clear()
        server.answer = { Answer(409, """{"data":null,"error":"Too many links"}""") }
        assertFalse(store.create(body))
        assertEquals("a refusal made none", listOf("POST /api/share-links"), server.asked)
        assertFalse(store.error == localized("shareLink.error.maybeCreated"))
    }

    @Test
    fun `an unclear answer makes no second token either`() = runBlocking {
        val tokens = McpStore(McpRepository(World(server).api), proofUpFront = { false })
        val token = """{"id":"t1","name":"Desk","permissions":[],"createdAt":"2026-12-26T08:00:00.000Z","expiresAt":null,"lastUsedAt":null,"revoked":false}"""
        server.answer = { if (it.method == "POST") Answer(503) else Answer.data("[$token]") }
        assertFalse(tokens.mintToken("Desk", McpTokenScope.entries.first()))
        assertEquals(listOf("POST /api/mcp/tokens", "GET /api/mcp/tokens"), server.asked)
        assertEquals(listOf("t1"), tokens.tokens.map { it.id })
        assertEquals(localized("settings.mcp.error.maybeCreated"), tokens.error)
    }
}
