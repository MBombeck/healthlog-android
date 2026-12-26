package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.localized
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `VisitQuestionReportTests.swift`: the open questions of a visit in the report made for it, ticked in sight and named by the visit, whatever the period is. */
class VisitQuestionReportTests : StoreTest() {
    private val visitID = "cmy1yl7yk00b1cvzk2slc8uxv"
    private val now = Instant.parse("2027-01-05T10:00:00Z")
    private val window = checkNotNull(ReportWindow.of(from = "2026-10-03", to = "2027-01-14"))

    private fun visit(id: String = visitID, questions: List<VisitQuestion>? = listOf(VisitQuestion(id = "b", text = "B"))) =
        EncounterDTO(id = id, occurredAt = now + Duration.ofDays(1), questions = questions)

    private suspend fun store(leaves: List<String>, form: UnifiedSharingStore.OutputForm = UnifiedSharingStore.OutputForm.zip, isOpen: Boolean = true): UnifiedSharingStore {
        server.answer = {
            Answer.data(
                if (it.url.encodedPath == "/api/meta/capabilities") {
                    """{"apiContractVersion":"1.51.0","share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],"selectionVersion":2,"groups":["vitals"],"leaves":[${leaves.joinToString(",") { leaf -> "\"$leaf\"" }}]}}"""
                } else {
                    """{"profile":null}"""
                },
            )
        }
        val profile = ReportSelectionStore(capabilities = ServerCapabilitiesRepository(world.api), profiles = ReportSelectionRepository(world.api))
        return UnifiedSharingStore(profile, form, now = { now }, calendar = Calendar(ZoneId.of("Europe/Berlin")), areVisitQuestionsOpen = { isOpen }).apply {
            presetWindow(this@VisitQuestionReportTests.window)
            load()
        }
    }

    private fun json(bytes: ByteArray): JsonObject = Json.parseToJsonElement(bytes.decodeToString()).jsonObject

    @Test
    fun `a report and a link name the visit as the examples of the server do`() {
        val selection = ReportSelection(leaves = listOf("PATIENT_IDENTITY", "VISIT_QUESTIONS"))
        val chosen = """"selection":{"v":2,"leaves":["PATIENT_IDENTITY","VISIT_QUESTIONS"]},"encounterId":"$visitID"}"""
        val report = HealthRecordExportRequest(ReportFormat.pdf, selection, HealthRecordExportRequest.Range(days = 90), encounterId = visitID)
        assertEquals(json("""{"format":"pdf","range":{"days":90},$chosen""".toByteArray()), json(encodeJSON(report)))
        val link = CreateShareLinkBody("Practice", rangeStart = "2026-09-25T19:32:53.030Z", rangeEnd = null, expiresAt = "2027-01-07T19:32:53.030Z", selection = selection, encounterId = visitID)
        val sent = json(encodeJSON(link))
        assertEquals("the app names the open end, the example leaves it out", JsonNull, sent["rangeEnd"])
        assertEquals(
            json("""{"label":"Practice","rangeStart":"2026-09-25T19:32:53.030Z","expiresAt":"2027-01-07T19:32:53.030Z",$chosen""".toByteArray()), JsonObject(sent - "rangeEnd"),
        )
    }

    @Test
    fun `a visit that is gone is said in the words of the app and leaves the choice`() = onMain {
        for (code in listOf("export.encounter.unknown", "share-link.encounter.unknown")) {
            val refusal = HLError.Server(422, code = code, message = "Visit not found")
            assertEquals(localized("visits.notFound"), refusal.userFacingDescription)
            val store = store(listOf("VISIT_QUESTIONS"))
            store.offerVisitQuestions(visit())
            assertTrue(store.dropsReportVisit(refusal))
            assertNull(store.visitQuestionsEncounterID)
            assertFalse(store.dropsReportVisit(HLError.Offline))
        }
    }

    @Test
    fun `opened from the visit it is ticked and named on every output, and the period stays what it was`() = onMain {
        val store = store(listOf("MEDICATION_LIST", "VISIT_QUESTIONS"))
        store.offerVisitQuestions(visit())
        assertEquals(listOf("VISIT_QUESTIONS"), store.chosen.toList())
        assertEquals(visitID, store.packageRequest()?.encounterId)
        assertEquals("2027-01-05T10:00:00Z", store.packageRequest()?.range?.endDate)
        store.setOutputForm(UnifiedSharingStore.OutputForm.pdf)
        assertEquals(visitID, store.pdfArguments(locale = "de")?.encounterID)
        store.setOutputForm(UnifiedSharingStore.OutputForm.link)
        store.linkLabel = "Praxis"
        assertEquals(visitID, store.shareLinkBody()?.encounterId)
        assertNull(store.shareLinkBody()?.rangeEnd)
        store.chooseLookBack(90)
        assertEquals("another period, the same visit", visitID, store.shareLinkBody()?.encounterId)
        store.toggle("VISIT_QUESTIONS")
        store.toggle("MEDICATION_LIST")
        assertNotNull(store.shareLinkBody())
        assertNull(store.shareLinkBody()?.encounterId)
    }

    @Test
    fun `a server without the entry or without the key is sent neither`() = onMain {
        for (isOpen in listOf(true, false)) {
            val store = store(if (isOpen) listOf("MEDICATION_LIST") else listOf("MEDICATION_LIST", "VISIT_QUESTIONS"), isOpen = isOpen)
            store.offerVisitQuestions(visit())
            assertEquals(emptyList<String>(), store.chosen.toList())
            store.selectAll()
            store.takeReportVisits(listOf(visit()))
            assertNotNull(store.packageRequest())
            assertNull(store.packageRequest()?.encounterId)
        }
    }

    @Test
    fun `from the general door the soonest visit with open questions stands, and another can be chosen`() = onMain {
        val store = store(listOf("VISIT_QUESTIONS"))
        store.takeReportVisits(listOf(visit("ticked", listOf(VisitQuestion(id = "a", text = "A", done = true))), visit("unread", null), visit("first"), visit("second")))
        assertNull("nothing is ticked by itself", store.visitQuestionsEncounterID)
        store.toggle("VISIT_QUESTIONS")
        assertEquals(listOf("first", "second"), store.reportVisits.map { it.id })
        assertEquals("first", store.visitQuestionsEncounterID)
        store.reportVisitID = "second"
        assertEquals("second", store.packageRequest()?.encounterId)
    }

    @Test
    fun `the visit the report was opened from stays chosen when the others arrive`() = onMain {
        val store = store(listOf("VISIT_QUESTIONS"))
        store.offerVisitQuestions(visit("mine"))
        store.takeReportVisits(listOf(visit("first"), visit("second")))
        assertEquals("mine", store.visitQuestionsEncounterID)
        assertEquals(listOf("mine", "first", "second"), store.reportVisits.map { it.id })
    }
}
