package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.CustomVaccineWrite
import dev.healthlog.android.models.VaccinationBoosterPlan
import dev.healthlog.android.models.VaccinationList
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What follows a dose: its way back, its documents, the next booster and vaccines of one's own. */
class VaccinationFollowUpTests : StoreTest() {
    private val dose = """{"id":"v1","occurredAt":"2026-12-01","antigenSlug":"tdap","vaccineName":"Boostrix"}"""
    private val document = """{"id":"doc-1","title":"Pass","kind":"VACCINATION"}"""
    private val own = """{"id":"own-1","name":"Travel","components":["typhoid"]}"""
    private var renewals = "[]"
    private var refusal: Answer? = null
    private val undo = UndoCoordinator()

    private suspend fun store(): VaccinationsStore {
        server.answer = { request ->
            val path = request.url.encodedPath
            when {
                request.method != "GET" && refusal != null -> checkNotNull(refusal)
                path == "/api/vaccinations" -> Answer.data("""{"vaccinations":[$dose],"renewals":$renewals}""")
                path == "/api/vaccinations/custom" && request.method == "GET" -> Answer.data("[$own]")
                path.startsWith("/api/vaccinations/custom") -> Answer.data(own)
                else -> Answer.data(dose.dropLast(1) + ""","documents":[$document]}""")
            }
        }
        return VaccinationsStore(VaccinationsRepository(world.api), undo).apply { load() }
    }

    private fun writes() = server.asked.filterNot { it.startsWith("GET") }

    @Test
    fun `a deleted dose comes back with its documents`() = onMain {
        val store = store()
        assertTrue(store.delete(store.vaccinations.single()))
        assertTrue(store.isEmpty)
        undo.performUndo()
        assertEquals("v1", store.vaccinations.single().id)
        assertEquals(listOf("doc-1"), store.documents["v1"]?.map { it.id })
        assertEquals(listOf("DELETE /api/vaccinations/v1", "POST /api/vaccinations/v1/restore"), writes())
    }

    @Test
    fun `a refused deletion offers no way back, and one after the sign-out does nothing`() = onMain {
        val store = store()
        refusal = Answer(422, """{"data":null,"error":"no"}""")
        assertFalse(store.delete(store.vaccinations.single()))
        assertNull(undo.current)
        refusal = null
        assertTrue(store.delete(store.vaccinations.single()))
        val asked = server.asked.size
        store.clearOnLogout()
        undo.performUndo()
        assertEquals(asked, server.asked.size)
        assertTrue(store.isEmpty)
    }

    @Test
    fun `planning reads the plan back, and a refused one keeps the dose and says what to do`() = onMain {
        val store = store()
        assertEquals(emptyList<Any>(), store.renewals)
        renewals = """[{"antigen":"tdap","dueAt":"2036-12-01T00:00:00.000Z"},{"antigen":"broken"}]"""
        val plan = VaccinationBoosterPlan.of(intervalMonths = 120, label = " Tdap ")
        assertTrue(store.planBooster(store.vaccinations.single(), plan))
        assertEquals(listOf("tdap"), store.renewals?.map { it.antigen })
        val body = server.requests.first { it.method == "POST" }.body?.utf8()
        assertEquals("""{"intervalMonths":120,"label":"Tdap"}""", body)
        refusal = Answer(422, """{"data":null,"error":"no"}""")
        assertFalse(store.planBooster(store.vaccinations.single(), plan))
        assertEquals(localized("vaccinations.booster.failed"), store.lastError)
        assertEquals("v1", store.vaccinations.single().id)
    }

    @Test
    fun `plans the grant holds back are not the same as none`() {
        assertNull(hlJson.decodeFromString<VaccinationList>("""{"vaccinations":[],"renewals":null}""").renewals)
        assertEquals("a server without the key has none", emptyList<Any>(), hlJson.decodeFromString<VaccinationList>("""{"vaccinations":[]}""").renewals)
    }

    @Test
    fun `an own vaccine needs a name and a disease the catalogue knows`() {
        fun write(name: String, vararg components: String) = CustomVaccineWrite.of(name = name, components = components.toSet(), typicalSeriesDoses = null, boosterIntervalMonths = 12)
        assertNull(write(" ", "typhoid"))
        assertNull(write("Travel"))
        assertNull(write("Travel", "nothing"))
        assertNull(write("x".repeat(CustomVaccineWrite.nameLimit + 1), "typhoid"))
        assertEquals("Travel" to listOf("typhoid"), write(" Travel ", "typhoid", "nothing")?.let { it.name to it.components })
    }

    @Test
    fun `an own vaccine is added, changed and removed, and a taken name says so`() = onMain {
        val store = store()
        store.loadCustomVaccines()
        assertEquals(listOf("own-1"), store.customVaccines.map { it.id })
        val body = checkNotNull(CustomVaccineWrite.of(name = "Travel", components = setOf("typhoid"), typicalSeriesDoses = 2, boosterIntervalMonths = null))
        assertNull(store.saveCustomVaccine(null, body, IdempotencyKey()))
        assertNull(store.saveCustomVaccine("own-1", body, IdempotencyKey()))
        assertEquals("once in the list", listOf("own-1"), store.customVaccines.map { it.id })
        refusal = Answer.refusal(409, "vaccination.custom.name-taken")
        assertEquals(localized("vaccinations.custom.nameTaken"), store.saveCustomVaccine(null, body, IdempotencyKey()))
        assertNotNull(store.deleteCustomVaccine(store.customVaccines.single()))
        assertEquals("a refusal keeps it", 1, store.customVaccines.size)
        refusal = Answer(404, "<html>404 page not found</html>")
        assertNotNull(store.deleteCustomVaccine(store.customVaccines.single()))
        assertEquals("a proxy says nothing about it", 1, store.customVaccines.size)
        refusal = Answer.refusal(404, "http.not_found")
        assertNull("gone already counts as removed", store.deleteCustomVaccine(store.customVaccines.single()))
        assertTrue(store.customVaccines.isEmpty())
    }
}
