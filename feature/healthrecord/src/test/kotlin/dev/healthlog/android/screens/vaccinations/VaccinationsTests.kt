package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationList
import dev.healthlog.android.models.VaccinationLotExpiry
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.models.VaccinationSite
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.stores.VaccinationsAvailability
import dev.healthlog.android.stores.VaccinationsStore
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `VaccinationsTests.swift` of iOS 1.7.3: the wire, the expiry of a batch, and writes that find their way back. */
class VaccinationsTests : HealthRecordTest() {
    private var world: HealthRecordWorld? = null

    @After
    fun close() {
        world?.close()
    }

    private fun dose(json: String): Vaccination = hlJson.decodeFromString(Vaccination.serializer(), json)

    private fun patch(value: VaccinationPatch): JsonObject = hlJson.encodeToJsonElement(VaccinationPatch.serializer(), value).jsonObject

    private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content

    /** The day in Berlin at noon. */
    private fun noon(day: String): Instant = Instant.parse("${day}T11:00:00Z")

    /** The doses of the Swift tests, loaded. [write] is what the server answers from then on. */
    private fun onStore(write: Pair<Int, String> = 200 to "{}", body: suspend (VaccinationsStore, HealthRecordWorld) -> Unit) {
        val world = HealthRecordWorld().also { this.world = it }
        world.handler = { method, path, _ ->
            if (!path.startsWith("/api/vaccinations")) null else if (method == "GET") 200 to """{"data":$LIST,"error":null,"meta":{"truncated":false,"limit":300}}""" else write
        }
        val store = world.container.vaccinationsStore
        onMain {
            store.load()
            body(store, world)
        }
    }

    private fun sent(world: HealthRecordWorld): Pair<String, JsonObject> =
        world.asked.last { it.path.startsWith("/api/vaccinations") && it.method != "GET" }.let { "${it.method} ${it.path}" to Json.parseToJsonElement(it.body).jsonObject }

    @Test
    fun `the list of a server is read, a row without an id is left out`() {
        val doses = hlJson.decodeFromString(VaccinationList.serializer(), LIST).vaccinations
        assertEquals(listOf("vac_flu", "vac_old"), doses.map { it.id })
        val (flu, old) = doses
        assertEquals("influenza" to "influenza", flu.antigenSlug to flu.catalogSlug)
        assertEquals("Vaxigrip Tetra", flu.vaccineName)
        assertEquals("FL4821" to VaccinationSite.leftArm, flu.lotNumber to flu.site)
        assertEquals("2026-10-14", flu.dayKey)
        assertEquals(listOf(Vaccination.SeriesPosition(antigen = "influenza", position = 4, total = null, booster = false)), flu.series)
        assertEquals("the name leads", "Dr. Beispiel", flu.practitioner?.displayName)
        assertEquals("Arm einen Tag schmerzhaft.\nSonst gut.", flu.note)
        assertNull("a server before 1.51 has no such field", flu.lotExpiryKey)
        assertNull("an unknown place reads as none", old.site)
        assertEquals(Vaccination.CustomVaccineRef(id = "cv1", name = "Mein Reiseimpfstoff", components = listOf("typhoid")), old.customVaccine)
        assertEquals(2 to 3, old.doseNumber to old.seriesDoses)
        assertEquals("1987-05-02", old.dayKey)
        for (raw in listOf("{}", """{"vaccinations":[]}""", """{"vaccinations":null,"renewals":"x"}""")) {
            assertTrue(raw, hlJson.decodeFromString(VaccinationList.serializer(), raw).vaccinations.isEmpty())
        }
    }

    @Test
    fun `the expiry of a batch is known by its key, even when it is empty`() {
        val with = dose(dose151("\"2027-08-31\""))
        assertEquals("2027-08-31" to "lotExpiresOn", with.lotExpiry to with.lotExpiryKey)
        assertNotNull(VaccinationsPresentation.lotExpiry(with))
        val without = dose(dose151("null"))
        assertEquals(null to "lotExpiresOn", without.lotExpiry to without.lotExpiryKey)
        assertNull(VaccinationsPresentation.lotExpiry(without))
        assertEquals(localized("vaccinations.series.booster"), VaccinationsPresentation.seriesText(without))
    }

    @Test
    fun `the doses come back out of the cache as they went in`() {
        val list = VaccinationList(
            listOf(
                Vaccination(
                    id = "a", occurredAt = "2026-10-14T12:00:00.000Z", antigenSlug = "influenza", lotNumber = "L1", site = VaccinationSite.nasal,
                    practitioner = Vaccination.Practitioner(id = "p", name = "Dr. A"), note = "x\ny", lotExpiry = "2027-01-31",
                ),
                dose(dose151("null")),
            ),
        )
        val stored = hlJson.encodeToString(VaccinationList.serializer(), list)
        val back = hlJson.decodeFromString(VaccinationList.serializer(), stored)
        assertEquals(list, back)
        assertEquals("lotExpiresOn", back.vaccinations.last().lotExpiryKey)
    }

    @Test
    fun `the expiry is offered by the doses, and without one by the version`() {
        val old = Vaccination(id = "o", occurredAt = "2026-01-01")
        val new = dose(dose151("null"))
        assertEquals("lotExpiresOn", VaccinationLotExpiry.writeKey(observed = listOf(new, old), serverVersion = "1.50.0"))
        assertNull("doses without the key", VaccinationLotExpiry.writeKey(observed = listOf(old), serverVersion = "1.51.0"))
        assertEquals("lotExpiresOn", VaccinationLotExpiry.writeKey(observed = emptyList(), serverVersion = "1.51.0"))
        assertNull(VaccinationLotExpiry.writeKey(observed = emptyList(), serverVersion = "1.50.1"))
        assertNull(VaccinationLotExpiry.writeKey(observed = emptyList(), serverVersion = null))
    }

    @Test
    fun `the expiry goes out only where the server takes it, and only when it changed`() {
        val draft = VaccinationDraft.of(null, now = noon("2026-11-12")).copy(choice = VaccinationDraft.Choice.Catalog("influenza"), lotExpiry = noon("2027-01-30"))
        fun body(key: String?) =
            hlJson.encodeToJsonElement(VaccinationCreate.serializer(), checkNotNull(draft.createBody(expiryKey = key, dateOnly = true))).jsonObject
        assertFalse("lotExpiresOn" in body(null))
        assertEquals("2027-01-30" to "2026-11-12", body("lotExpiresOn").let { it.text("lotExpiresOn") to it.text("occurredAt") })
        val dose = dose(dose151("\"2027-08-31\""))
        val edit = VaccinationDraft.of(dose)
        assertTrue(checkNotNull(edit.patch(dose, expiryKey = "lotExpiresOn")).isEmpty)
        val cleared = patch(checkNotNull(edit.copy(lotExpiry = null).patch(dose, expiryKey = "lotExpiresOn")))
        assertEquals(mapOf("lotExpiresOn" to JsonNull), cleared.toMap())
    }

    @Test
    fun `a new dose is one request, and the answer takes the place of the preview`() = onStore(201 to """{"data":${dose151("null")},"error":null}""") { store, world ->
        val draft = VaccinationDraft.of(null, now = noon("2026-11-28")).copy(choice = VaccinationDraft.Choice.Catalog("tdap"), lotNumber = "  AB12 ", doseNumber = 4, note = "\n")
        val body = checkNotNull(draft.createBody(expiryKey = null, dateOnly = true))
        val attempt = CreateAttempt<VaccinationCreate>()
        val key = attempt.key.raw
        val preview = draft.preview(of = null, id = "pending-1", customVaccines = emptyList(), practitioners = emptyList(), expiryKey = null)
        assertEquals("vac_new", store.create(body, preview = preview, attempt = attempt)?.id)
        assertEquals(listOf("vac_new", "vac_flu", "vac_old"), store.vaccinations.map { it.id })
        val (request, sent) = sent(world)
        assertEquals("POST /api/vaccinations", request)
        assertEquals(key, world.asked.last { it.method == "POST" && it.path == "/api/vaccinations" }.key)
        assertEquals(mapOf("occurredAt" to "2026-11-28", "antigenSlug" to "tdap", "lotNumber" to "AB12", "doseNumber" to "4"), sent.mapValues { it.value.jsonPrimitive.content })
        assertNull(store.lastError)
    }

    @Test
    fun `a refused dose leaves the list as it was and says why in words`() {
        for ((code, sentence) in listOf("vaccination.identity-required" to "vaccinations.form.identityHint", "vaccination.invalid" to "vaccinations.saveFailed")) {
            onStore(422 to """{"data":null,"error":"occurredAt: must not be in the future","meta":{"errorCode":"$code"}}""") { store, _ ->
                val before = store.vaccinations
                val preview = Vaccination(id = "pending-2", occurredAt = "2026-11-01")
                assertNull(store.create(VaccinationCreate(occurredAt = "2026-11-01"), preview = preview, attempt = CreateAttempt()))
                assertEquals(before, store.vaccinations)
                assertEquals(localized(sentence), store.lastError)
            }
        }
    }

    @Test
    fun `an edit sends what changed, a cleared field as null`() =
        onStore(200 to """{"data":{"id":"vac_flu","occurredAt":"2026-10-14T12:00:00.000Z","antigenSlug":"influenza","lotNumber":"FL9999"},"error":null}""") { store, world ->
            val flu = checkNotNull(store.vaccination("vac_flu"))
            val draft = VaccinationDraft.of(flu).copy(lotNumber = "FL9999", site = null)
            val patch = checkNotNull(draft.patch(flu, expiryKey = null))
            val preview = draft.preview(of = flu, id = flu.id, customVaccines = emptyList(), practitioners = emptyList(), expiryKey = null)
            assertEquals("FL9999", store.update(flu, patch, preview = preview)?.lotNumber)
            val (request, sent) = sent(world)
            assertEquals("PATCH /api/vaccinations/vac_flu", request)
            assertEquals(setOf("lotNumber", "site"), sent.keys)
            assertEquals(JsonNull, sent["site"])
        }

    @Test
    fun `a refused edit and a refused deletion bring the dose back`() = onStore(422 to """{"data":null,"error":"invalid","meta":{"errorCode":"vaccination.invalid"}}""") { store, _ ->
        val before = store.vaccinations
        val flu = before.first()
        val draft = VaccinationDraft.of(flu).copy(lotNumber = "X")
        val preview = draft.preview(of = flu, id = flu.id, customVaccines = emptyList(), practitioners = emptyList(), expiryKey = null)
        assertNull(store.update(flu, checkNotNull(draft.patch(flu, expiryKey = null)), preview = preview))
        assertEquals(before, store.vaccinations)
        assertEquals(localized("vaccinations.saveFailed"), store.lastError)
        assertFalse(store.delete(flu))
        assertEquals(before, store.vaccinations)
        assertEquals(localized("vaccinations.deleteFailed"), store.lastError)
    }

    @Test
    fun `an edit without a change sends nothing`() = onStore { store, world ->
        val flu = checkNotNull(store.vaccination("vac_flu"))
        assertEquals(flu, store.update(flu, checkNotNull(VaccinationDraft.of(flu).patch(flu, expiryKey = null)), preview = flu))
        assertTrue(world.asked.none { it.path.startsWith("/api/vaccinations") && it.method != "GET" })
    }

    @Test
    fun `the area is offered from 1_38 on, while the module is on and the route is there`() {
        assertTrue(VaccinationsAvailability.isAvailable(moduleEnabled = true, serverVersion = null, routeMissing = false))
        assertTrue(VaccinationsAvailability.isAvailable(moduleEnabled = true, serverVersion = "1.38.0", routeMissing = false))
        assertFalse(VaccinationsAvailability.isAvailable(moduleEnabled = true, serverVersion = "1.37.9", routeMissing = false))
        assertFalse(VaccinationsAvailability.isAvailable(moduleEnabled = false, serverVersion = "1.50.0", routeMissing = false))
        assertFalse(VaccinationsAvailability.isAvailable(moduleEnabled = true, serverVersion = "1.50.0", routeMissing = true))
    }

    @Test
    fun `every vaccine of the catalogue has a name`() {
        for (slug in VaccineCatalog.slugs) assertFalse(slug, VaccineCatalog.name(slug).orEmpty().startsWith("vaccinations."))
        assertEquals(VaccineCatalog.slugs.toSet(), VaccineCatalog.sortedByName().map { it.first }.toSet())
    }

    private fun dose151(expiry: String) =
        """{"id":"vac_new","occurredAt":"2026-12-01","antigenSlug":"tdap","vaccineName":null,"doseNumber":null,"seriesDoses":null,"lotNumber":"AB12","lotExpiresOn":$expiry,"site":null,"catalogEntry":{"slug":"tdap","atc":"J07AJ52","category":"standard"},"customVaccineId":null,"customVaccine":null,"series":[{"antigen":"tetanus","position":4,"total":3,"booster":true}],"practitioner":null,"note":null}"""

    private companion object {
        /** A server 1.50, every key of its schema. Invented values only. */
        const val LIST = """{"vaccinations":[
            {"id":"vac_flu","occurredAt":"2026-10-14T12:00:00.000Z","antigenSlug":"influenza","vaccineName":"Vaxigrip Tetra","doseNumber":null,"seriesDoses":null,"lotNumber":"FL4821","site":"LEFT_ARM",
             "catalogEntry":{"slug":"influenza","atc":"J07BB02","category":"standard60"},"customVaccineId":null,"customVaccine":null,"series":[{"antigen":"influenza","position":4,"total":null,"booster":false}],
             "practitioner":{"id":"p1","name":"Dr. Beispiel","specialty":"GENERAL","practice":"Praxis am Markt","location":null},"encounter":null,"reminderId":"rem_1","note":"Arm einen Tag schmerzhaft.\nSonst gut."},
            {"id":"vac_old","occurredAt":"1987-05-02T00:00:00.000Z","antigenSlug":null,"vaccineName":"Tetanol","doseNumber":2,"seriesDoses":3,"lotNumber":null,"site":"SOMEWHERE_NEW","catalogEntry":null,
             "customVaccineId":"cv1","customVaccine":{"id":"cv1","name":"Mein Reiseimpfstoff","components":["typhoid"]},"series":[],"practitioner":null,"note":null},
            {"occurredAt":"2020-01-01T12:00:00.000Z","antigenSlug":"mmr"}],"renewals":null}"""
    }
}
