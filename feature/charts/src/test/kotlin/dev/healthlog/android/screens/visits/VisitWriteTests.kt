package dev.healthlog.android.screens.visits

import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.RelatedLinks
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitChoices
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitLimit
import dev.healthlog.android.models.VisitLinks
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.VisitPermissions
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitSide
import dev.healthlog.android.util.encodeJSON
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `VisitWriteTests.swift`: what the form sends, what an edit leaves alone, and what the pages say of a visit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VisitWriteTests {
    private val now: Instant = Instant.ofEpochSecond(1_800_000_000)

    /** A procedure with something filed in every family; one lab result is withheld by the grant. */
    private val visit = Visit(
        id = "enc_1", occurredAt = now, status = "DONE", kind = "PROCEDURE",
        practitioner = Visit.Practitioner(id = "p1", name = "Dr. A", specialty = null, practice = null),
        reason = "Anlass", bodySite = "Knie", laterality = VisitSide.left,
        links = VisitLinks(
            documents = listOf(VisitLinks.Target(id = "d1", label = "Bericht")), labResults = listOf(VisitLinks.Target(id = "l1")),
            conditions = listOf(VisitLinks.Target(id = "e1", label = "Knieschmerz")),
        ),
        related = RelatedLinks(listOf(RelatedLink(kind = RelatedLink.Kind.medication, recordID = "m1", label = "Ibuprofen", date = null))),
    )

    private fun json(text: ByteArray): JsonObject = Json.parseToJsonElement(text.decodeToString()).jsonObject
    private fun sent(create: VisitCreate) = json(encodeJSON(create))
    private fun sent(patch: VisitPatch) = json(encodeJSON(patch))
    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.content
    private fun JsonObject.texts(key: String) = get(key)?.jsonArray?.map { it.jsonPrimitive.content }

    @Test
    fun `a new visit with nothing but a time names the time, the status and the kind`() {
        val body = sent(VisitDraft.new(at = now).createBody(now))
        assertEquals(setOf("occurredAt", "status", "kind"), body.keys)
        assertEquals("DONE", body.text("status"))
    }

    @Test
    fun `a new visit sends what was filled, its texts trimmed, and its medications by a route of their own`() {
        val body = sent(
            VisitDraft.new(kind = "PROCEDURE", at = now)
                .copy(reason = "  eins\nzwei \n", bodySite = " Knie ", laterality = VisitSide.right, practitionerId = "p1", documentIds = listOf("d1"), medicationIds = listOf("m1"))
                .createBody(now),
        )
        assertEquals("eins\nzwei", body.text("reason"))
        assertEquals("Knie", body.text("bodySite"))
        assertEquals("RIGHT", body.text("laterality"))
        assertEquals(listOf("d1"), body.texts("documentIds"))
        assertFalse("labResultIds" in body)
        assertTrue(body.keys.none { "medication" in it.lowercase() })
    }

    @Test
    fun `an untouched edit sends nothing, a cleared field null, and unfiling the rest of the family`() {
        val draft = VisitDraft.of(visit)
        assertTrue(draft.patch(visit).isEmpty)
        assertEquals(listOf("m1"), draft.medicationIds)
        val body = sent(draft.copy(reason = " ", laterality = null, practitionerId = null, documentIds = emptyList()).patch(visit))
        assertEquals(setOf("reason", "laterality", "practitionerId", "documentIds"), body.keys)
        for (key in listOf("reason", "laterality", "practitionerId")) assertEquals(key, JsonNull, body[key])
        assertEquals(JsonArray(emptyList()), body["documentIds"])
    }

    @Test
    fun `a record the grant withholds stays filed through an edit`() {
        val draft = VisitDraft.of(visit)
        val more = draft.copy(labResultIds = VisitLinkFamily.toggling("l2", isOn = true, ids = draft.labResultIds))
        assertEquals(listOf("l1", "l2"), more.patch(visit).labResultIds)
        assertEquals(listOf("l2"), VisitLinkFamily.toggling("l1", isOn = false, ids = listOf("l1", "l2")))
        assertEquals(listOf("l1"), VisitLinkFamily.toggling("l1", isOn = true, ids = listOf("l1")))
        val full = List(VisitLimit.links) { it.toString() }
        assertEquals(full, VisitLinkFamily.toggling("more", isOn = true, ids = full))
    }

    @Test
    fun `the medications to file and to take off`() {
        val change = VisitDraft.of(visit).copy(medicationIds = listOf("m2")).medicationChange(listOf("m1"))
        assertEquals(VisitDraft.MedicationChange(added = listOf("m2"), removed = listOf("m1")), change)
    }

    @Test
    fun `an edit opens only once everything filed against the visit is known`() {
        assertNotNull(VisitSheet.editable(visit, related = true))
        assertNull(VisitSheet.editable(visit.copy(related = null), related = true))
        assertNotNull("a server before 1.43 names no related records", VisitSheet.editable(visit.copy(related = null), related = false))
        assertNull(VisitSheet.editable(visit.copy(links = null), related = false))
        assertNull(VisitSheet.editable(null, related = false))
    }

    @Test
    fun `a booked visit asks for no outcome, and a procedure for its site`() {
        val draft = VisitDraft.new(at = now + Duration.ofHours(1), kind = "OTHER")
        assertTrue(draft.isPlanned(isEditing = false, now = now))
        assertTrue(draft.copy(status = "PLANNED").isPlanned(isEditing = true, now = now))
        assertFalse(draft.copy(status = "DONE").isPlanned(isEditing = true, now = now))
        assertFalse(draft.showsBodySite)
        assertTrue(draft.copy(kind = "PROCEDURE").showsBodySite)
        assertTrue(VisitDraft.of(visit).showsBodySite)
    }

    @Test
    fun `a booked visit whose time has come asks for its outcome, whatever its status still says`() {
        val draft = VisitDraft.new(at = now - Duration.ofDays(1)).copy(status = "PLANNED")
        assertFalse(draft.isPlanned(isEditing = true, now = now))
        assertFalse("it starts now", draft.copy(occurredAt = now).isPlanned(isEditing = true, now = now))
    }

    @Test
    fun `no procedure is offered before 1_40, and always the kind the visit has`() {
        assertFalse("PROCEDURE" in VisitChoices.kinds(keeping = "OTHER", procedures = false))
        assertTrue("PROCEDURE" in VisitChoices.kinds(keeping = "PROCEDURE", procedures = false))
        assertEquals("SOMETHING_NEW", VisitChoices.kinds(keeping = "SOMETHING_NEW", procedures = true).last())
    }

    @Test
    fun `the times the picker offers hold the one the visit has`() {
        val old = Instant.ofEpochSecond(-5_000_000_000)
        assertTrue(old in VisitsPresentation.pickerRange(old, now, ZoneOffset.UTC))
        assertTrue(now + Duration.ofDays(365) in VisitsPresentation.pickerRange(now, now, ZoneOffset.UTC))
    }

    @Test
    fun `related records are the list of the server, else the links of the visit without the withheld ones`() {
        assertEquals(listOf("m1"), VisitsPresentation.related(visit).map { it.recordID })
        assertEquals(listOf("d1", "e1"), VisitsPresentation.related(visit.copy(related = null)).map { it.recordID })
    }

    @Test
    fun `a procedure reads as its site and side, else as who the visit was with`() {
        assertTrue(VisitsPresentation.procedureTitle(visit).startsWith("Knie, "))
        val bare = Visit(id = "x", occurredAt = now, practitioner = Visit.Practitioner(id = null, name = "Dr. A", specialty = null, practice = null))
        assertEquals("Dr. A", VisitsPresentation.procedureTitle(bare))
        assertFalse(VisitsScreen.showsProcedures(listOf(bare), knowsProcedures = true))
        assertTrue(VisitsScreen.showsProcedures(listOf(visit), knowsProcedures = true))
        assertFalse(VisitsScreen.showsProcedures(listOf(visit), knowsProcedures = false))
    }

    @Test
    fun `the search of a picker holds every word, without accents`() {
        val options = listOf(VisitLinkOption("1", "Hämoglobin", "12.11.2026"), VisitLinkOption("2", "Kreatinin", "12.11.2026"))
        assertEquals(listOf("1"), VisitLinkOption.matching("hamo 12.11", options).map { it.id })
        assertEquals(2, VisitLinkOption.matching(" ", options).size)
        assertEquals(emptyList<VisitLinkOption>(), VisitLinkOption.matching("zink", options))
    }

    @Test
    fun `without the key of the server no question shows and none is asked for`() {
        fun visit(status: String, questions: List<VisitQuestion>?) = Visit(id = "v", occurredAt = now, status = status, questions = questions)
        val planned = visit("PLANNED", listOf(VisitQuestion(id = "q", text = "Creme täglich?")))
        assertFalse(VisitQuestionsCard.isShown(planned, canEdit = true, isOpen = false))
        assertTrue(VisitQuestionsCard.isShown(planned, canEdit = false, isOpen = true))
        assertTrue(VisitQuestionsCard.isShown(visit("PLANNED", emptyList()), canEdit = true, isOpen = true))
        assertFalse(VisitQuestionsCard.isShown(visit("PLANNED", emptyList()), canEdit = false, isOpen = true))
        assertFalse(VisitQuestionsCard.isShown(visit("PLANNED", null), canEdit = true, isOpen = true))
        assertFalse(VisitQuestionsCard.isShown(visit("DONE", emptyList()), canEdit = true, isOpen = true))
    }

    @Test
    fun `a question can be ticked while the visit is booked and with the right to edit it`() {
        val planned = Visit(id = "v", occurredAt = now, status = "PLANNED")
        assertTrue(VisitQuestionsCard.isWritable(planned, canEdit = true))
        assertFalse(VisitQuestionsCard.isWritable(planned, canEdit = false))
        assertFalse(VisitQuestionsCard.isWritable(planned.copy(status = "DONE"), canEdit = true))
    }

    @Test
    fun `the owner may do everything the server knows`() {
        val owner = VisitPermissions.owner
        assertTrue(owner.canAdd && owner.canManage && owner.canFileDirectly)
        assertTrue(VisitLinkFamily.entries.all { it.isAllowed(by = owner, related = true) })
        assertFalse(VisitLinkFamily.medications.isAllowed(by = owner, related = false))
    }

    @Test
    fun `the procedures stand under their year, the newest first`() {
        val groups = VisitYearGroup.groups(listOf(visit, visit.copy(id = "b", occurredAt = Instant.parse("2021-02-03T07:00:00Z"))), ZoneOffset.UTC)
        assertEquals(listOf(2027, 2021), groups.map { it.id })
    }
}
