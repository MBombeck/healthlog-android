package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.HealthRecordExportError
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `ReportSelectionStoreTests.swift`: what may be in a report comes from the server, and what is in it from the person. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportSelectionStoreTests {
    @get:Rule
    val server = TestServer()
    private val leaves = listOf("WEIGHT", "PULSE", "LAB_RESULTS", "MEDICATION_LIST", "MOOD")
    private val withoutMood = leaves - "MOOD"
    private var capabilities = capabilitiesAnswer(leaves)
    private var profile = Answer.data("""{"profile":null}""")
    private var saved = Answer(500)
    private val store by lazy {
        World(server).let { ReportSelectionStore(capabilities = ServerCapabilitiesRepository(it.api), profiles = ReportSelectionRepository(it.api)) }
    }

    @Before
    fun answer() {
        server.answer = { request ->
            when {
                request.url.encodedPath == "/api/meta/capabilities" -> capabilities
                request.method == "PUT" -> saved
                else -> profile
            }
        }
    }

    private fun quoted(names: List<String>) = names.joinToString(",") { "\"$it\"" }

    private fun capabilitiesAnswer(leaves: List<String>, selectionVersion: Int = 2) = Answer.data(
        """
        {"apiContractVersion":"1.34.2","share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],
         "selectionVersion":$selectionVersion,"groups":["vitals","labs"],"leaves":[${quoted(leaves)}]}}
        """,
    )

    private fun profileAnswer(leaves: List<String>, format: String = "pdf", rangeDays: Int = 180, includeCharts: Boolean = false) = Answer.data(
        """{"profile":{"v":2,"leaves":[${quoted(leaves)}],"format":"$format","rangeDays":$rangeDays,"includeCharts":$includeCharts}}""",
    )

    @Test
    fun loadAdoptsProfile() = runBlocking {
        profile = profileAnswer(listOf("PULSE", "LAB_RESULTS"))
        store.loadIfNeeded()
        assertTrue(store.isReady)
        assertEquals(leaves, store.vocabulary)
        assertEquals(listOf("vitals", "labs"), store.groups)
        assertTrue(store.hasSavedProfile)
        assertEquals(Triple(ReportFormat.pdf, 180, false), Triple(store.format, store.rangeDays, store.includeCharts))
        assertNull(store.notice)
        assertEquals(listOf("PULSE", "LAB_RESULTS"), store.currentSelection.leaves)
    }

    @Test
    fun nullProfileChoosesNothing() = runBlocking {
        store.loadIfNeeded()
        assertTrue(store.isReady)
        assertFalse(store.hasSavedProfile)
        assertEquals("nothing is chosen for somebody", ReportSelection.empty, store.resolvedSelection)
    }

    @Test
    fun retiredLeafIsDropped() = runBlocking {
        profile = profileAnswer(listOf("PULSE", "RETIRED_LEAF"))
        store.loadIfNeeded()
        assertEquals(setOf("PULSE"), store.chosen)
        assertEquals(ReportSelectionStore.Notice.DroppedRetiredLeaves(count = 1), store.notice)
    }

    @Test
    fun `without names, or with a newer grammar, there is nothing to choose`() = runBlocking {
        for (answer in listOf(capabilitiesAnswer(emptyList()), capabilitiesAnswer(leaves, selectionVersion = 3))) {
            capabilities = answer
            store.reload()
            assertEquals(ReportSelectionStore.Phase.Unavailable(ReportSelectionStore.Unavailability.NoVocabulary), store.phase)
            assertEquals(emptyList<String>(), store.vocabulary)
            assertNull(store.resolvedSelection)
        }
    }

    @Test
    fun capabilitiesFailureIsSurfaced() = runBlocking {
        capabilities = Answer(500, "{}")
        store.loadIfNeeded()
        val phase = store.phase as ReportSelectionStore.Phase.Unavailable
        assertTrue(phase.why is ReportSelectionStore.Unavailability.LoadFailed)
        assertNull(store.resolvedSelection)
    }

    @Test
    fun editing() = runBlocking {
        store.loadIfNeeded()
        store.choose(leaves)
        assertEquals(leaves, store.currentSelection.leaves)
        store.selectNone()
        assertEquals(emptyList<String>(), store.currentSelection.leaves)
        store.toggle("MOOD")
        assertTrue(store.isChosen("MOOD"))
        store.toggle("MOOD")
        store.toggle("NOT_A_LEAF")
        assertEquals(emptySet<String>(), store.chosen)
        store.choose(listOf("NOT_A_LEAF", "PULSE"))
        assertEquals(setOf("PULSE"), store.chosen)
    }

    @Test
    fun saveRoundTrip() = runBlocking {
        saved = profileAnswer(listOf("PULSE", "LAB_RESULTS"), format = "package", rangeDays = 365, includeCharts = true)
        store.loadIfNeeded()
        store.toggle("LAB_RESULTS")
        store.toggle("PULSE")
        store.format = ReportFormat.`package`
        store.rangeDays = 365
        store.includeCharts = true
        store.save()
        val sent = server.requests.single { it.method == "PUT" }.body?.utf8().orEmpty()
        val wanted = """{"v":2,"leaves":["PULSE","LAB_RESULTS"],"format":"package","rangeDays":365,"includeCharts":true}"""
        assertEquals("these five and nothing else", Json.parseToJsonElement(wanted), Json.parseToJsonElement(sent))
        assertNull(store.saveError)
        assertTrue(store.hasSavedProfile)
        assertEquals(setOf("PULSE", "LAB_RESULTS"), store.chosen)
        assertEquals(Triple(ReportFormat.`package`, 365, true), Triple(store.format, store.rangeDays, store.includeCharts))
    }

    /** A report without health data is allowed. */
    @Test
    fun saveEmptySelection() = runBlocking {
        saved = profileAnswer(emptyList())
        store.loadIfNeeded()
        store.selectNone()
        store.save()
        assertTrue(server.requests.single { it.method == "PUT" }.body?.utf8().orEmpty().contains("\"leaves\":[]"))
        assertNull(store.saveError)
        assertTrue(store.isReady)
    }

    @Test
    fun unknownLeafRebuild() = runBlocking {
        store.loadIfNeeded()
        store.choose(leaves)
        capabilities = capabilitiesAnswer(withoutMood)
        assertTrue(store.handleExportFailure(HealthRecordExportError.UnknownLeaf))
        assertEquals(2, server.asked.count { it == "GET /api/meta/capabilities" })
        assertEquals(ReportSelectionStore.Notice.RebuiltFromCapabilities, store.notice)
        assertEquals(withoutMood, store.currentSelection.leaves)
    }

    /** The server names what it refuses. Its own list may still have it. */
    @Test
    fun saveRefusedForNamedLeaves() = runBlocking {
        saved = Answer(
            422, """{"data":null,"error":"unknown","meta":{"errorCode":"report-selection.leaves.unknown","unknownLeaves":["MOOD"]}}""",
        )
        store.loadIfNeeded()
        store.choose(leaves)
        store.save()
        assertEquals(1, server.requests.count { it.method == "PUT" })
        assertNull(store.saveError)
        assertEquals(ReportSelectionStore.Notice.RebuiltFromCapabilities, store.notice)
        assertEquals(withoutMood, store.currentSelection.leaves)
    }

    @Test
    fun unrelatedFailureIsNotHandled() = runBlocking {
        store.loadIfNeeded()
        store.choose(leaves)
        assertFalse(store.handleExportFailure(HLError.Server(429, code = null, message = "Too many requests")))
        assertNull(store.notice)
        assertEquals(leaves, store.currentSelection.leaves)
    }
}
