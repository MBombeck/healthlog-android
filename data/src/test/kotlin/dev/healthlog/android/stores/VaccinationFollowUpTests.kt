package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.CustomVaccineWrite
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationBoosterPlan
import dev.healthlog.android.models.VaccinationList
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.services.RecordFiling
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
        assertNull(store.saveCustomVaccine(null, body, RecordFiling()))
        assertNull(store.saveCustomVaccine("own-1", body, RecordFiling()))
        assertEquals("once in the list", listOf("own-1"), store.customVaccines.map { it.id })
        refusal = Answer.refusal(409, "vaccination.custom.name-taken")
        assertEquals(localized("vaccinations.custom.nameTaken"), store.saveCustomVaccine(null, body, RecordFiling()))
        assertNotNull(store.deleteCustomVaccine(store.customVaccines.single()))
        assertEquals("a refusal keeps it", 1, store.customVaccines.size)
        refusal = Answer(404, "<html>404 page not found</html>")
        assertNotNull(store.deleteCustomVaccine(store.customVaccines.single()))
        assertEquals("a proxy says nothing about it", 1, store.customVaccines.size)
        refusal = Answer.refusal(404, "http.not_found")
        assertNull("gone already counts as removed", store.deleteCustomVaccine(store.customVaccines.single()))
        assertTrue(store.customVaccines.isEmpty())
    }

    // RecordRefreshTests.swift: a page reads its record itself, so a list that is older or was never read neither hides it nor calls it gone.

    /** [list] and [row] are what the server answers from then on; anything else is a refusal. */
    private var list: Answer = Answer(400, REFUSED)
    private var row: Answer = Answer(400, REFUSED)

    private fun bareStore(): VaccinationsStore {
        server.answer = { if (it.url.encodedPath == "/api/vaccinations") list else row }
        return VaccinationsStore(VaccinationsRepository(world.api), undo)
    }

    @Test
    fun `a dose the loaded list does not have opens and joins the list`() = onMain {
        list = Answer.data("""{"vaccinations":[],"renewals":[]}""")
        row = Answer.data(dose)
        val store = bareStore().apply { load() }
        assertTrue(store.hasLoaded)
        assertNull(store.vaccination(id = "v1"))
        assertEquals(RecordRefreshResult.read, store.refresh(id = "v1"))
        assertEquals(listOf("v1"), store.vaccinations.map { it.id })
        store.load(forceRevalidate = true)
        assertTrue(store.vaccinations.isEmpty())
        assertNotNull("the page keeps it", store.vaccination(id = "v1"))
    }

    @Test
    fun `without a list the dose opens, and one row does not pass for the whole list`() = onMain {
        row = Answer.data(dose)
        val store = bareStore().apply { load() }
        assertFalse(store.hasLoaded)
        assertEquals(RecordRefreshResult.read, store.refresh(id = "v1"))
        assertNotNull(store.vaccination(id = "v1"))
        assertTrue(store.isEmpty)
        store.clearOnLogout()
        assertNull(store.vaccination(id = "v1"))
    }

    @Test
    fun `only the 404 of the server makes a dose gone, a failed read keeps what is known`() = onMain {
        list = Answer.data("""{"vaccinations":[$dose],"renewals":[]}""")
        val store = bareStore()
        assertEquals(RecordRefreshResult.failed, store.refresh(id = "v1"))
        store.load()
        assertEquals(RecordRefreshResult.failed, store.refresh(id = "v1"))
        assertNotNull(store.vaccination(id = "v1"))
        row = Answer(404, """{"data":null,"error":"Vaccination not found"}""")
        assertEquals(RecordRefreshResult.gone, store.refresh(id = "v1"))
        assertNull(store.vaccination(id = "v1"))
        assertTrue(store.isEmpty)
    }

    @Test
    fun `a dose opened without the list can be deleted, a refusal brings it back`() = onMain {
        row = Answer.data(dose)
        val store = bareStore()
        store.refresh(id = "v1")
        val opened = checkNotNull(store.vaccination(id = "v1"))
        row = Answer(400, REFUSED)
        assertFalse(store.delete(opened))
        assertEquals(opened, store.vaccination(id = "v1"))
        row = Answer.data("""{"deleted":true}""")
        assertTrue(store.delete(opened))
        assertNull(store.vaccination(id = "v1"))
    }

    @Test
    fun `an own vaccine whose answer was lost is found again and gets the new name`() = onMain {
        val taken = Answer.refusal(409, "vaccination.custom.name-taken")
        var post = taken
        var known = "[]"
        server.answer = {
            when (it.method) {
                "GET" -> Answer.data(known)
                "POST" -> post
                else -> Answer.data("""{"id":"cv","name":"Dukoral","components":["cholera"]}""")
            }
        }
        val store = VaccinationsStore(VaccinationsRepository(world.api), undo)
        val filing = RecordFiling<CustomVaccineWrite, Vaccination.CustomVaccineRef>()
        fun write(name: String) = checkNotNull(CustomVaccineWrite.of(name = name, components = setOf("cholera"), typicalSeriesDoses = null, boosterIntervalMonths = null))
        store.loadCustomVaccines()
        known = """[{"id":"other","name":"Dukorall","components":["typhoid"]}]"""
        assertEquals("someone else's vaccine of that name", localized("vaccinations.custom.nameTaken"), store.saveCustomVaccine(null, write("Dukorall"), filing))
        post = Answer(503, "{}")
        assertNotNull(store.saveCustomVaccine(null, write("Dukral"), filing))
        post = taken
        known = """[{"id":"cv","name":"Dukral","components":["cholera"]}]"""
        assertNull(store.saveCustomVaccine(null, write("Dukoral"), filing))
        assertEquals("PATCH /api/vaccinations/custom/cv", writes().last())
        assertEquals(listOf("Dukoral"), store.customVaccines.map { it.name })
    }

    private companion object {
        const val REFUSED = """{"data":null,"error":"x"}"""
    }
}
