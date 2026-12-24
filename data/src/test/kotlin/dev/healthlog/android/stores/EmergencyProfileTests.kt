package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.records.EmergencyBloodType
import dev.healthlog.android.models.records.EmergencyProfile
import dev.healthlog.android.models.records.EmergencyProfileDraft
import dev.healthlog.android.models.records.EmergencyText
import dev.healthlog.android.models.records.OrganDonorStatus
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.EmergencyProfileRepository
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyProfileTests : StoreTest() {
    private val stored = EmergencyProfile(bloodType = EmergencyBloodType.oPositive, organDonor = OrganDonorStatus.yes, contacts = EmergencyText.Text("Alex, 0151"), note = EmergencyText.Unreadable)
    private val json = """{"bloodType":"O_POS","organDonor":"YES","advanceDirective":null,"contacts":" Alex, 0151 ","contactsUnreadable":false,"implants":null,"implantsUnreadable":false,"note":null,"noteUnreadable":true}"""
    private var write: () -> Answer = { Answer.data("""{"bloodType":"A_NEG","organDonor":"YES"}""") }

    private suspend fun store(read: Answer = Answer.data(json)): EmergencyProfileStore {
        server.answer = { if (it.method == "PATCH") write() else read }
        return EmergencyProfileStore(EmergencyProfileRepository(world.api)).apply { load() }
    }

    @Test
    fun `an unreadable text is not an empty one, and a value of a later server stays apart`() {
        assertEquals(stored, hlJson.decodeFromString<EmergencyProfile>(json))
        val later = hlJson.decodeFromString<EmergencyProfile>("""{"bloodType":"RH_NULL"}""")
        assertEquals(EmergencyBloodType.unrecognized, later.bloodType)
        assertTrue("an untouched form never writes it back", EmergencyProfileDraft.of(later).patch(from = later).isEmpty)
        assertTrue(EmergencyProfileDraft.of(stored).patch(from = stored).isEmpty)
    }

    @Test
    fun `only what changed goes out, and a cleared fact goes as null`() {
        val draft = EmergencyProfileDraft.of(stored).copy(bloodType = null, contacts = "   ", implants = " Herzschrittmacher \n")
        val body = hlJson.parseToJsonElement(encodeJSON(draft.patch(from = stored)).decodeToString()).jsonObject
        assertEquals(setOf("bloodType", "contacts", "implants"), body.keys)
        assertEquals(listOf(JsonNull, JsonNull), listOf(body["bloodType"], body["contacts"]))
        assertEquals("\"Herzschrittmacher\"", body["implants"].toString())
        assertEquals("a new text takes the place of the unreadable one", RecordPatchField.Set("Neu"), EmergencyProfileDraft.of(stored).copy(note = "Neu").patch(from = stored).note)
    }

    @Test
    fun `a save shows the answer of the server, and a refused one keeps the profile and says why`() = onMain {
        val store = store()
        assertTrue(store.save(EmergencyProfileDraft.of(stored).copy(bloodType = EmergencyBloodType.aNegative)))
        assertEquals(EmergencyBloodType.aNegative, store.profile?.bloodType)
        write = { Answer(422, """{"data":null,"error":"refused"}""") }
        val before = store.profile
        assertFalse(store.save(EmergencyProfileDraft.of(checkNotNull(before)).copy(note = "Neu")))
        assertNotNull(store.saveError)
        assertEquals(before, store.profile)
    }

    @Test
    fun `without a profile there is no card, any other failure can be tried again`() = onMain {
        for (status in listOf(403, 404)) assertEquals("$status", EmergencyProfileStore.State.Unavailable, store(Answer(status, """{"data":null,"error":"x"}""")).state)
        assertEquals(EmergencyProfileStore.State.Failed, store(Answer(422, """{"data":null,"error":"x"}""")).state)
    }

    @Test
    fun `it goes out for the owner and the guardian of a managed profile only`() {
        assertEquals(APIClient.RecordRoute.GuardianRecord, APIClient.recordRoute(EmergencyProfileRepository.path))
        assertEquals(APIClient.RecordRoute.Section(AccountAccessSection.profile), APIClient.recordRoute("/api/anamnesis/facts"))
        assertEquals(APIClient.RecordRoute.Section(AccountAccessSection.illness), APIClient.recordRoute("/api/symptoms/definitions"))
        assertEquals("defining a symptom takes the right to manage", APIClient.RecordRoute.Manage(AccountAccessSection.illness), APIClient.recordRoute("/api/symptoms/definitions/a", HTTPMethod.patch))
        assertEquals(APIClient.RecordRoute.Section(AccountAccessSection.profile), APIClient.recordRoute("/api/practitioners"))
    }
}
