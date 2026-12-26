package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.models.ShareLinkSelectionPolicy
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.services.pdf.ReportLocale
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The page that shares the record: two questions, then the form. From
 * `UnifiedSharingModelTests.swift`, `UnifiedSharingFormChoiceTests.swift` and
 * `UnifiedSharingReportLanguageTests.swift`. What the four forms send is held by
 * the recorded exchanges in `overview/sharing.json`.
 */
class UnifiedSharingTests : StoreTest() {
    private val anchor = Instant.ofEpochSecond(1_700_000_000)
    private val vocabulary = listOf("WEIGHT", "PULSE", "LAB_RESULTS", "MEDICATION_LIST", "MOOD", "INSURANCE")
    private val linkLeaves = ShareLinkSelectionPolicy.offeredLeaves(from = vocabulary)

    private fun quoted(leaves: List<String>) = leaves.joinToString(",") { "\"$it\"" }

    private fun profile(leaves: List<String>, days: Int = 180) =
        """{"profile":{"v":2,"leaves":[${quoted(leaves)}],"format":"pdf","rangeDays":$days,"includeCharts":false}}"""

    /** The two reads, and what a write is answered with. */
    private fun answers(saved: List<String>? = null, written: String = profile(listOf("PULSE", "LAB_RESULTS"), days = 30)) {
        server.answer = { request ->
            Answer.data(
                when {
                    request.url.encodedPath == "/api/meta/capabilities" ->
                        """{"apiContractVersion":"1.34.2","share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],"selectionVersion":2,"groups":["vitals","labs","medications","sensitive"],"leaves":[${quoted(vocabulary)}]}}"""
                    request.method == "PUT" -> written
                    saved != null -> profile(saved)
                    else -> """{"profile":null}"""
                },
            )
        }
    }

    private fun store(form: UnifiedSharingStore.OutputForm? = null) = UnifiedSharingStore(
        profile = ReportSelectionStore(capabilities = ServerCapabilitiesRepository(world.api), profiles = ReportSelectionRepository(world.api)),
        form = form, now = { anchor }, calendar = Calendar(ZoneId.of("UTC")),
    ).apply { linkLabel = "Dr. Test" }

    @Test
    fun `two questions, and the form last`() {
        assertEquals(listOf(UnifiedSharingStore.Question.what, UnifiedSharingStore.Question.period, UnifiedSharingStore.Question.form), UnifiedSharingStore.questionOrder)
        assertEquals(listOf("link", "pdf", "zip", "fhir"), UnifiedSharingStore.OutputForm.entries.map { it.rawValue })
        assertEquals(listOf(30, 90, 180, 365), UnifiedSharingStore.periodOptions)
    }

    @Test
    fun `nothing is chosen at first, and everything only on the word of the person`() = onMain {
        answers()
        val store = store(UnifiedSharingStore.OutputForm.pdf)
        assertTrue(store.chosen.isEmpty())
        assertEquals(ReportSelection.empty, UnifiedSharingStore.defaultSelection)
        store.load()
        assertTrue(store.chosen.isEmpty())
        store.selectAll()
        assertEquals(vocabulary.toSet(), store.chosen)
        store.clearSelection()
        assertTrue(store.chosen.isEmpty())
    }

    @Test
    fun `the choice is the saved profile, read and written back`() = onMain {
        answers(saved = listOf("PULSE", "MOOD"))
        val store = store(UnifiedSharingStore.OutputForm.pdf)
        store.load()
        assertEquals(setOf("PULSE", "MOOD"), store.chosen)
        assertEquals(180, store.periodDays)
        store.toggle("MOOD")
        store.toggle("LAB_RESULTS")
        store.periodDays = 30
        store.save()
        val sent = Json.parseToJsonElement(server.requests.single { it.method == "PUT" }.body?.utf8().orEmpty()).jsonObject
        assertEquals(setOf("\"PULSE\"", "\"LAB_RESULTS\""), sent.getValue("leaves").let { it as kotlinx.serialization.json.JsonArray }.map { it.toString() }.toSet())
        assertEquals("30", sent.getValue("rangeDays").toString())
        assertEquals("2", sent.getValue("v").toString())
        assertEquals("\"${ReportFormat.pdf.rawValue}\"", sent.getValue("format").toString())
        assertEquals(30, store.periodDays)
    }

    @Test
    fun `the period and the end of the link are two things`() {
        val store = store(UnifiedSharingStore.OutputForm.link)
        fun after(days: Long) = anchor.plus(days, ChronoUnit.DAYS)
        store.periodDays = 365
        store.expiresAt = after(30)
        assertEquals(365, store.periodDays)
        store.periodDays = 30
        assertEquals(after(30), store.expiresAt)
        store.expiresAt = null
        assertEquals(listOf(UnifiedSharingStore.ExpiryIssue.Missing), store.validateExpiry())
        store.expiresAt = after(-1)
        assertEquals(listOf(UnifiedSharingStore.ExpiryIssue.NotInFuture), store.validateExpiry())
        store.expiresAt = after(91)
        assertEquals(listOf(UnifiedSharingStore.ExpiryIssue.TooFarAhead(maxDays = 90)), store.validateExpiry())
        store.expiresAt = after(30)
        store.periodDays = 365
        assertTrue("a year on a link of thirty days is fine", store.validateExpiry().isEmpty())
    }

    // MARK: - The form

    @Test
    fun `without a form nothing can be made`() = onMain {
        answers()
        val store = store()
        store.load()
        assertNull(store.outputForm)
        assertFalse(store.canProduce)
        assertNull(store.shareLinkBody())
        assertNull(store.pdfArguments(locale = "de"))
        assertNull(store.packageRequest())
        assertFalse(store.prepareFHIRScope())
    }

    @Test
    fun `the first tap on the link takes out what a link may not carry, and says so`() = onMain {
        answers(saved = vocabulary)
        val store = store()
        store.load()
        assertEquals("nothing is cut before the choice", vocabulary, store.offeredLeaves)
        assertEquals(vocabulary.toSet(), store.chosen)
        store.setOutputForm(UnifiedSharingStore.OutputForm.link)
        assertEquals(linkLeaves, store.offeredLeaves)
        assertEquals(linkLeaves.toSet(), store.chosen)
        assertEquals(listOf("INSURANCE"), store.droppedForForm)
        assertTrue(store.canProduce)
        assertEquals(linkLeaves, store.shareLinkBody()?.selection?.leaves)
    }

    @Test
    fun `a form given at the start runs the same steps, also after the profile came`() = onMain {
        answers(saved = vocabulary)
        val preset = store(UnifiedSharingStore.OutputForm.link).apply { load() }
        val tapped = store().apply {
            load()
            setOutputForm(UnifiedSharingStore.OutputForm.link)
        }
        assertEquals(UnifiedSharingStore.OutputForm.link, preset.outputForm)
        assertTrue(preset.canProduce)
        assertEquals(tapped.chosen, preset.chosen)
        assertEquals(tapped.droppedForForm, preset.droppedForForm)
        assertEquals(tapped.shareLinkBody(), preset.shareLinkBody())
    }

    @Test
    fun `an empty choice makes neither a link nor a package`() = onMain {
        answers()
        for (form in listOf(UnifiedSharingStore.OutputForm.link, UnifiedSharingStore.OutputForm.zip)) {
            val store = store(form)
            store.load()
            assertTrue(store.isDocumentsOnly)
            assertTrue(store.needsSectionChoice)
            assertFalse(store.canProduce)
            store.selectAll()
            assertFalse(store.needsSectionChoice)
            assertTrue(store.canProduce)
        }
    }

    @Test
    fun `the days of a visit stay until a form is chosen and end with FHIR`() {
        val window = checkNotNull(ReportWindow.of(from = "2023-10-01", to = "2023-11-10"))
        val store = store()
        store.presetWindow(window)
        assertEquals(window, store.window)
        store.setOutputForm(UnifiedSharingStore.OutputForm.pdf)
        assertEquals(window, store.window)
        store.setOutputForm(UnifiedSharingStore.OutputForm.fhir)
        assertNull(store.window)
    }

    @Test
    fun `the language of the report begins as the one of the app and can be another`() = onMain {
        answers(saved = vocabulary)
        val store = store(UnifiedSharingStore.OutputForm.pdf)
        store.load()
        assertEquals(ReportLocale.of(AppLanguage.current), store.reportLanguage)
        store.reportLanguage = ReportLocale.of(AppLanguage.de)
        assertEquals("de", store.pdfArguments(locale = store.reportLanguage.rawValue)?.locale)
        assertNotNull(store.pdfArguments(locale = "en")?.selection)
        store.clearOnLogout()
        assertEquals(ReportLocale.of(AppLanguage.current), store.reportLanguage)
        assertNull(store.outputForm)
    }
}
