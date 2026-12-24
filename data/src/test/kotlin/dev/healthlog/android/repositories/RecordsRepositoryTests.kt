package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.records.AllergyCategory
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyDTO
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.AllergySeverity
import dev.healthlog.android.models.records.AllergyStatus
import dev.healthlog.android.models.records.AllergyType
import dev.healthlog.android.models.records.FamilyHistoryEntryDTO
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.hlJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `RecordsRepositoryTests.swift`: allergies and family history. */
class RecordsRepositoryTests : RecordRepositoryTest() {
    private val allergies by lazy { World(server).let { AllergiesRepository(it.api, it.outbox) } }
    private val family by lazy { World(server).let { FamilyHistoryRepository(it.api, it.outbox) } }

    private fun quoted(text: String?) = text?.let { "\"$it\"" }

    private fun allergy(
        id: String,
        substance: String = "Penicillin",
        category: String = "MEDICATION",
        type: String = "ALLERGY",
        severity: String? = null,
        status: String = "ACTIVE",
        onsetAt: String? = null,
        reaction: String? = null,
        note: String? = null,
    ) = """{"id":"$id","substance":"$substance","category":"$category","type":"$type","severity":${quoted(severity)},"status":"$status","onsetAt":${quoted(onsetAt)},""" +
        """"reaction":${quoted(reaction)},"note":${quoted(note)},"createdAt":"","updatedAt":""}"""

    private fun relative(id: String, relationship: String, condition: String, age: Int? = null, note: String? = null) =
        """{"id":"$id","relationship":"$relationship","condition":"$condition","ageAtOnset":$age,"note":${quoted(note)},"createdAt":"","updatedAt":""}"""

    private fun decodeAllergy(json: String) = hlJson.decodeFromString(AllergyDTO.serializer(), json)

    private fun decodeRelative(json: String) = hlJson.decodeFromString(FamilyHistoryEntryDTO.serializer(), json)

    private fun fields(patch: AllergyPatch) = hlJson.encodeToJsonElement(AllergyPatch.serializer(), patch).jsonObject.toMap()

    private fun fields(patch: FamilyHistoryPatch) = hlJson.encodeToJsonElement(FamilyHistoryPatch.serializer(), patch).jsonObject.toMap()

    @Test
    fun `an allergy without details has none`() {
        val penicillin = decodeAllergy(allergy("a1"))
        assertEquals(Triple("a1", "Penicillin", AllergyCategory.medication), Triple(penicillin.id, penicillin.substance, penicillin.category))
        assertNull(penicillin.severity)
        assertEquals(listOf(null, null, null), listOf(penicillin.onsetAt, penicillin.reaction, penicillin.note))
    }

    @Test
    fun `an allergy with details has them`() {
        val peanut = decodeAllergy(
            allergy("a2", "Peanut", "FOOD", severity = "SEVERE", onsetAt = "2010-06-01T00:00:00.000Z", reaction = "Anaphylaxis", note = "Carries an epi-pen"),
        )
        assertEquals(Triple(AllergySeverity.severe, "Anaphylaxis", "Carries an epi-pen"), Triple(peanut.severity, peanut.reaction, peanut.note))
    }

    @Test
    fun `words from a newer server have their fallback`() {
        val unknown = decodeAllergy(allergy("a3", "X", "NEW_CAT", "NEW_TYPE", "NEW_SEV", "NEW_STATUS"))
        assertEquals(AllergyCategory.other to AllergyType.allergy, unknown.category to unknown.type)
        assertEquals(AllergySeverity.unknown to AllergyStatus.unknown, unknown.severity to unknown.status)
    }

    @Test
    fun `a relative the app does not know is another one`() {
        val entry = decodeRelative(relative("f1", "NEW_REL", "Diabetes"))
        assertEquals(FamilyRelationship.other to "Diabetes", entry.relationship to entry.condition)
        assertNull(entry.ageAtOnset)
        assertNull(entry.note)
    }

    @Test
    fun `an entry with details has them`() {
        val entry = decodeRelative(relative("f2", "MOTHER", "Breast cancer", age = 52, note = "BRCA1"))
        assertEquals(Triple(FamilyRelationship.mother, 52, "BRCA1"), Triple(entry.relationship, entry.ageAtOnset, entry.note))
    }

    @Test
    fun `a change of nothing names nothing`() = assertEquals(emptyMap<String, Any>(), fields(AllergyPatch()))

    @Test
    fun `cleared is null, changed is the value, and the rest stays away`() {
        val patch = AllergyPatch(
            substance = RecordPatchField.Set("Updated"), severity = RecordPatchField.Clear, onsetAt = RecordPatchField.Clear,
            reaction = RecordPatchField.Set("Hives"), note = RecordPatchField.Clear,
        )
        val expected = mapOf(
            "substance" to JsonPrimitive("Updated"), "severity" to JsonNull, "onsetAt" to JsonNull, "reaction" to JsonPrimitive("Hives"), "note" to JsonNull,
        )
        assertEquals(expected, fields(patch))
    }

    @Test
    fun `a change survives its time in the queue`() {
        val patch = AllergyPatch(category = RecordPatchField.Set(AllergyCategory.food), severity = RecordPatchField.Clear, note = RecordPatchField.Set("epi-pen"))
        val back = hlJson.decodeFromString(AllergyPatch.serializer(), hlJson.encodeToString(AllergyPatch.serializer(), patch))
        assertEquals(patch, back)
        assertEquals(RecordPatchField.Clear, back.severity)
        assertEquals(RecordPatchField.Unchanged, back.status)
        assertEquals(RecordPatchField.Set(AllergyCategory.food), back.category)
    }

    @Test
    fun `the age of a relative is cleared or changed`() {
        assertEquals(mapOf("ageAtOnset" to JsonNull), fields(FamilyHistoryPatch(ageAtOnset = RecordPatchField.Clear)))
        val patch = FamilyHistoryPatch(ageAtOnset = RecordPatchField.Set(40))
        val back = hlJson.decodeFromString(FamilyHistoryPatch.serializer(), hlJson.encodeToString(FamilyHistoryPatch.serializer(), patch))
        assertEquals(patch, back)
        assertEquals(40, back.ageAtOnset.value)
    }

    @Test
    fun `the list is asked for with or without what no longer holds`() = runBlocking<Unit> {
        server.answer = { Answer.data("[${allergy("a1", severity = "MODERATE")}]") }
        assertEquals(listOf("Penicillin"), allergies.list(includeInactive = false).map { it.substance })
        assertEquals(listOf("GET /api/allergies"), server.asked)
        assertEquals("false" to "100", query("includeInactive") to query("limit"))
    }

    @Test
    fun `a new allergy is posted and comes back`() = runBlocking<Unit> {
        server.answer = { Answer(201, """{"data":${allergy("a9", "Latex", "ENVIRONMENT")},"error":null}""") }
        assertEquals("a9", allergies.create(AllergyCreate(substance = "Latex", category = AllergyCategory.environment)).id)
        assertEquals(listOf("POST /api/allergies"), server.asked)
    }

    @Test
    fun `a change is a patch and brings the new row`() = runBlocking<Unit> {
        server.answer = { Answer.data(allergy("a1", severity = "SEVERE")) }
        assertEquals(AllergySeverity.severe, allergies.update("a1", AllergyPatch(severity = RecordPatchField.Set(AllergySeverity.severe))).severity)
        assertEquals(listOf("PATCH /api/allergies/a1"), server.asked)
    }

    @Test
    fun `deleting says that it is deleted`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"deleted":true}""") }
        assertTrue(allergies.delete("a1"))
        assertEquals(listOf("DELETE /api/allergies/a1"), server.asked)
    }

    @Test
    fun `a delete that says nothing is no failure`() = runBlocking<Unit> {
        server.answer = { Answer(200, """{"data":{}}""") }
        assertFalse(allergies.delete("a1"))
    }

    @Test
    fun `the family history is read, changed and deleted`() = runBlocking<Unit> {
        server.answer = {
            when (it.method) {
                "GET" -> Answer.data("[${relative("f1", "FATHER", "Hypertension", age = 45)}]")
                "PATCH" -> Answer.data(relative("f1", "FATHER", "Hypertension"))
                else -> Answer.data("""{"deleted":true}""")
            }
        }
        assertEquals(FamilyRelationship.father, family.list().first().relationship)
        assertNull(family.update("f1", FamilyHistoryPatch(ageAtOnset = RecordPatchField.Clear)).ageAtOnset)
        assertTrue(family.delete("f1"))
        assertEquals(listOf("GET /api/family-history", "PATCH /api/family-history/f1", "DELETE /api/family-history/f1"), server.asked)
    }

    @Test
    fun `an entry that is gone is recognised`() = runBlocking<Unit> {
        server.answer = { Answer(404, """{"data":null,"error":"Allergy not found"}""") }
        assertTrue(AllergiesRepository.isNotFound(checkNotNull(failure { allergies.get("missing") })))
    }
}
