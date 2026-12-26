package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.screens.labs.LabsChangesDismissStore
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeCoordinator
import kotlinx.coroutines.CoroutineScope
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The values and the catalogue: each half for itself, taken back, written without a network, and in the order of the page. */
class LabsStoreTests : StoreTest() {
    private val undo = UndoCoordinator()
    private val store by lazy { LabsStore(LabsRepository(world.api, world.outbox), undo = undo) }
    private val failure = Answer(422, """{"data":null,"error":"boom"}""")

    private fun row(id: String, analyte: String, day: String = "2026-06-10", marker: String? = null) =
        """{"id":"$id","biomarkerId":${marker?.let { "\"$it\"" }},"panel":null,"analyte":"$analyte","value":1,"unit":"x","takenAt":"${day}T08:00:00.000Z",""" +
            """"source":"MANUAL","hasNote":false,"rangeStatus":"in-range","createdAt":"${day}T08:00:00.000Z","updatedAt":"${day}T08:00:00.000Z"}"""

    private fun marker(id: String, name: String) = """{"id":"$id","name":"$name","unit":"x","hasContext":false,"createdAt":"","updatedAt":""}"""
    private fun values(vararg rows: String) = Answer.data("""{"results":[${rows.joinToString(",")}],"meta":{"total":${rows.size},"limit":500,"offset":0}}""")
    private fun catalogue(vararg markers: String) = Answer.data("""{"biomarkers":[${markers.joinToString(",")}]}""")

    /** Overview and layout are 404 unless given: a server that has neither. */
    private fun serve(labs: Answer, markers: Answer = catalogue(), overview: Answer = Answer(404), write: (RecordedRequest) -> Answer = { Answer(404) }) {
        server.answer = { request ->
            val path = request.url.encodedPath
            when {
                request.method == "GET" && path == "/api/labs" -> labs
                request.method == "GET" && path == "/api/biomarkers" -> markers
                path == "/api/labs/overview" -> overview
                path == "/api/settings/module-list-layout" -> Answer(404)
                else -> write(request)
            }
        }
    }

    private fun loaded(vararg rows: String, body: suspend CoroutineScope.() -> Unit) = onMain {
        serve(values(*rows))
        store.load()
        body()
    }

    // MARK: - Each half for itself

    @Test
    fun `a catalogue that fails does not take the values with it, and a retry ends the notice`() = onMain {
        serve(values(row("lab_1", "Ferritin")), markers = failure)
        store.load()
        assertEquals(listOf("Ferritin"), store.labs.map { it.analyte })
        assertEquals(1, store.total)
        assertNotNull(store.biomarkerCatalogError)
        assertNull("the values are there", store.lastError)
        assertFalse(store.isLoading)
        serve(values(row("lab_1", "Ferritin")), markers = catalogue(marker("bm_1", "Ferritin")))
        store.reloadBiomarkers()
        assertNull(store.biomarkerCatalogError)
        assertEquals(1, store.biomarkers.size)
        assertEquals(1, store.labs.size)
    }

    @Test
    fun `values that fail say so, and the catalogue makes up no rows`() = onMain {
        serve(failure, markers = catalogue(marker("bm_1", "Ferritin")))
        store.load()
        assertEquals(0, store.labs.size)
        assertNotNull(store.lastError)
        assertFalse(store.isLoading)
        assertFalse(store.isDisabled)
    }

    @Test
    fun `a module that is off empties the page without an error`() = loaded(row("a", "Glucose")) {
        val off = Answer(403, """{"data":null,"error":"Module disabled","meta":{"errorCode":"module.disabled","module":"labs"}}""")
        serve(off, markers = off)
        store.load()
        assertTrue(store.isDisabled)
        assertEquals(0, store.labs.size)
        assertNull(store.lastError)
    }

    // MARK: - Taken away and back

    @Test
    fun `a deleted value is gone at once and comes back with the undo`() = loaded(row("a", "Glucose")) {
        serve(values(row("a", "Glucose")), write = { Answer.data(if (it.method == "DELETE") """{"deleted":true}""" else """{"restored":1}""") })
        store.deleteLab("a", undoMessage = "removed")
        assertEquals(0, store.labs.size)
        assertEquals(listOf("a"), store.pendingRestoreIDs)
        assertEquals("removed", undo.current?.message)
        undo.performUndo()
        assertTrue("POST /api/labs/restore" in server.asked)
        assertEquals(emptyList<String>(), store.pendingRestoreIDs)
        assertEquals(1, store.labs.size)
    }

    @Test
    fun `a deletion that waits stays done, one that is refused comes back to its place`() = loaded(
        row("a", "Glucose"), row("b", "Ferritin"), row("c", "Iron"),
    ) {
        serve(values(), write = { Answer(503) })
        store.deleteLab("b", undoMessage = "removed")
        assertEquals(listOf("a", "c"), store.labs.map { it.id })
        assertNotNull("it can still be taken back", undo.current)
        assertEquals(1, world.outbox.pendingCount())
        serve(values(), write = { failure })
        store.deleteLab("a", undoMessage = "removed")
        assertEquals("all three are of one day, and it was the first", listOf("a", "c"), store.labs.map { it.id })
        assertEquals(listOf("b"), store.pendingRestoreIDs)
        assertNull(undo.current)
        assertNotNull(store.lastError)
    }

    // MARK: - Without a network

    @Test
    fun `what is entered without the server is shown and waits once`() = onMain {
        server.answer = { Answer(503) }
        assertTrue(store.createLab(LabResultCreate(analyte = "Glucose", value = 5.4, unit = "mmol/L", takenAt = "2026-07-04T08:00:00.000Z")))
        assertNull(store.lastError)
        assertEquals(listOf("Glucose"), store.labs.map { it.analyte })
        assertEquals(LabRangeStatus.unknown, store.labs.single().rangeStatus)
        assertTrue(store.createBiomarker(BiomarkerCreate(name = "Ferritin", unit = "ng/mL")))
        assertEquals(listOf("Ferritin"), store.biomarkers.map { it.name })
        assertEquals(listOf(OutboxKind.createLab, OutboxKind.createBiomarker), world.outbox.snapshot().map { it.kind })
    }

    @Test
    fun `the notice is asked about the stored reading with the server's verdict, and never about one that waits`() = onMain {
        val asked = mutableListOf<LabRangeStatus>()
        store.thresholdNudge = ThresholdNudgeCoordinator(
            isOptedIn = { true }, serverHasEscalated = { asked += it.rangeStatus; false }, isDebounced = { false }, recordNudge = {}, clearDebounce = {},
            schedule = { _, _ -> true },
        )
        val body = LabResultCreate(analyte = "Glucose", value = 250.0, unit = "x", takenAt = "2026-07-04T08:00:00.000Z")
        serve(values(), write = { Answer.data(row("new", "Glucose").replace("in-range", "above")) })
        assertTrue(store.createLab(body))
        assertEquals(listOf(LabRangeStatus.above), asked)
        server.answer = { Answer(503) }
        assertTrue(store.createLab(body))
        assertEquals(1, asked.size)
    }

    @Test
    fun `without the server a deleted value comes back, a marker takes its change and goes with its values`() = onMain {
        serve(
            values(row("new", "Glucose", day = "2026-06-12", marker = "bm"), row("mid", "Iron", day = "2026-06-11"), row("old", "Glucose", marker = "bm")),
            markers = catalogue(marker("bm", "Glucose")),
        )
        store.load()
        server.answer = { Answer(503) }
        store.deleteLab("mid", undoMessage = "removed")
        undo.performUndo()
        assertEquals(listOf("new", "mid", "old"), store.labs.map { it.id })
        assertEquals(3, store.total)
        assertEquals(emptyList<String>(), store.pendingRestoreIDs)
        assertTrue(store.updateBiomarker("bm", BiomarkerPatch(name = "Fasting glucose", lowerBound = RecordPatchField.Set(70.0), context = RecordPatchField.Clear)))
        assertEquals("Fasting glucose" to 70.0, store.biomarkers.single().let { it.name to it.lowerBound })
        assertTrue(store.deleteBiomarker("bm"))
        assertEquals(emptyList<String>(), store.biomarkers.map { it.id })
        assertEquals("the server deletes them with it", listOf("mid"), store.labs.map { it.id })
        assertEquals(1, store.total)
        assertNull(store.lastError)
    }

    // MARK: - The page

    @Test
    fun `without an overview each marker stands once, with its newest value, by name`() = loaded(
        row("new", "Glucose"), row("blank", "", day = "2026-06-09"), row("c", "albumin", day = "2026-06-08"), row("old", "glucose", day = "2026-06-01"),
    ) {
        assertEquals(listOf("albumin", "Glucose"), store.markerIndex.map { it.name })
        assertEquals(listOf("c" to 1, "new" to 2), store.markerIndex.map { it.latest.id to it.count })
        assertEquals(listOf("blank"), store.blankAnalyteRows.map { it.id })
        assertEquals(listOf(LabMarkerSections.flatID to null), store.markerSections.map { it.id to it.title })
        assertEquals(listOf("new", "blank", "c", "old"), store.sortedByDate.map { it.id })
        store.markerIndex
        assertEquals("built once for the same values", 1, store.markerListBuildCount)
    }

    @Test
    fun `the overview gives the groups, their order, and the names of the catalogue`() = onMain {
        val ferritin = """{"key":"bio-1","count":3,"trend":[20,null,21.5],"latest":${row("lab-1", "Ferritin (S)", marker = "bio-1")}}"""
        val iron = """{"key":"iron","count":1,"trend":[],"latest":${row("lab-2", "Iron")}}"""
        val zinc = """{"key":"zinc","count":1,"trend":[],"latest":${row("lab-3", "Zinc")}}"""
        val group = """{"key":"g","label":"Iron status","markerKeys":["iron","bio-1","gone"],"counts":{"inRange":1,"below":1,"above":0,"unknown":0},"status":"below"}"""
        serve(
            values(), markers = catalogue(marker("bio-1", "Ferritin")),
            overview = Answer.data("""{"markers":[$zinc,$iron,$ferritin],"categories":[$group],"grouped":true}"""),
        )
        store.load()
        assertEquals(listOf("Ferritin", "Iron", "Zinc"), store.markerIndex.map { it.name })
        assertEquals(listOf("g", LabMarkerSections.unlistedID), store.markerSections.map { it.id })
        assertEquals(listOf("Ferritin", "Iron"), store.markerSections.first().entries.map { it.name })
        assertEquals("Iron status", store.markerSections.first().title)
        assertEquals(LabRangeStatus.below, store.markerSections.first().status)
        assertEquals(listOf("Zinc"), store.markerSections.last().entries.map { it.name })
    }

    @Test
    fun `a closed notice about the last report goes with the account`() {
        LabsChangesDismissStore.setDismissedPanelDate("2026-11-18")
        store.clearOnLogout()
        assertEquals(null, LabsChangesDismissStore.dismissedPanelDate())
    }

    // MARK: - Markers that became one

    @Test
    fun `a marker that was merged leads to the one that holds its values`() = onMain {
        val catalogue = catalogue(marker("bio-1", "Ferritin"), marker("bio-2", "Ferritin (S)"))
        serve(values(), markers = catalogue)
        store.load()
        val old = store.biomarkers.last()
        serve(values(), markers = catalogue, write = {
            Answer(404, """{"data":null,"error":"Not found","meta":{"errorCode":"labs.biomarker.notFound","mergedInto":"bio-1"}}""")
        })
        assertFalse(store.deleteBiomarker("bio-2"))
        assertEquals("bio-1", store.resolvedBiomarker(old).id)
    }

    @Test
    fun `other names of a marker are sent once each`() {
        assertEquals(listOf("a", "b", "c"), LabsStore.cleanAliases(listOf(" a ", "A", "", "b", "c")))
        assertEquals(LabsStore.maxAliases, LabsStore.cleanAliases(List(60) { "name $it" }).size)
    }
}
