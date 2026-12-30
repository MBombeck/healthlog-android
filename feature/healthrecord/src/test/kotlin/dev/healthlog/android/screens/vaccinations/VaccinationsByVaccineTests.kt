package dev.healthlog.android.screens.vaccinations

import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationsListLayout
import dev.healthlog.android.models.VaccinationsListLayoutPut
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.stores.VaccinationsStore
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The doses by vaccine: the choice of the account, and what stands under which name. */
class VaccinationsByVaccineTests : HealthRecordTest() {
    private val world = HealthRecordWorld()
    private var saves = 200

    @After
    fun close() {
        ServerFeatureKeys.record(emptyList())
        world.close()
    }

    private fun onStore(groupBy: String?, features: List<String> = listOf("settings.vaccinations-group-by"), body: suspend (VaccinationsStore) -> Unit) {
        ServerFeatureKeys.record(features)
        world.handler = { method, path, sent ->
            when {
                path != LAYOUT -> null
                method == "GET" && groupBy == null -> 500 to "{}"
                method == "GET" -> 200 to """{"data":{"version":1,"lists":{"labs":{"groupBy":"flat"},"vaccinations":{"groupBy":"$groupBy"}}},"error":null}"""
                saves != 200 -> saves to """{"data":null,"error":"no"}"""
                else -> 200 to """{"data":{"version":1,"lists":{"vaccinations":{"groupBy":"${if ("flat" in sent) "flat" else "category"}"}}},"error":null}"""
            }
        }
        val store = world.container.vaccinationsStore
        onMain {
            store.load()
            body(store)
        }
    }

    private fun dose(id: String, name: String, series: String = "") =
        hlJson.decodeFromString(Vaccination.serializer(), """{"id":"$id","occurredAt":"2026-0$id-14","vaccineName":"$name","series":[$series]}""")

    private fun at(antigen: String, position: Int) = """{"antigen":"$antigen","position":$position,"total":3,"booster":false}"""

    @Test
    fun `the choice of the account is read, a missing one is by vaccine`() {
        fun read(json: String) = hlJson.decodeFromString(VaccinationsListLayout.serializer(), json).isByVaccine
        assertEquals(false, read("""{"version":1,"lists":{"vaccinations":{"groupBy":"flat"}}}"""))
        for (json in listOf("""{"lists":{"vaccinations":{"groupBy":"category"}}}""", """{"lists":{"labs":{"groupBy":"flat"}}}""", "{}")) assertTrue(json, read(json))
    }

    @Test
    fun `only this list goes out, so the choice of another one stays`() {
        assertEquals("""{"version":1,"list":"vaccinations","groupBy":"flat"}""", hlJson.encodeToString(VaccinationsListLayoutPut.serializer(), VaccinationsListLayoutPut(isByVaccine = false)))
    }

    @Test
    fun `a server without the choice is not asked, and the doses stand by date`() = onStore("category", features = emptyList()) { store ->
        assertNull(store.isByVaccine)
        assertTrue(world.asked.none { it.path == LAYOUT })
        assertTrue(store.vaccinations.isNotEmpty())
    }

    @Test
    fun `a choice that cannot be read does not hold back the doses`() = onStore(null) { store ->
        assertEquals(true, store.isByVaccine)
        assertTrue(store.vaccinations.isNotEmpty())
        assertNull(store.lastError)
    }

    @Test
    fun `a new choice is sent, and one that did not arrive is taken back`() = onStore("category") { store ->
        store.group(byVaccine = false)
        assertEquals(false, store.isByVaccine)
        assertEquals(1, world.asked.count { it.method == "PUT" && it.path == LAYOUT })
        saves = 422
        store.group(byVaccine = true)
        assertEquals("what the server still has", false, store.isByVaccine)
        assertNotNull(store.lastError)
    }

    @Test
    fun `a combined dose stands under each of its vaccines with its place there`() {
        val groups = VaccinationsPresentation.vaccineGroups(
            listOf(dose("3", "Boostrix", at("tetanus", 2) + "," + at("diphtheria", 1)), dose("2", "Tetanol", at("tetanus", 1)), dose("1", "Unbekannt")),
        )
        assertEquals(listOf(listOf("3"), listOf("3", "2"), listOf("1")), groups.map { group -> group.rows.map { it.dose.id } })
        assertEquals("one that has no place comes last, under its name", "Unbekannt", groups.last().title)
        val (diphtheria, tetanus) = groups
        assertEquals(localized("vaccinations.series.ofTotal %lld %lld", 1, 3), VaccinationsPresentation.lines(diphtheria.rows[0], diphtheria.title).first)
        assertEquals(localized("vaccinations.series.ofTotal %lld %lld", 2, 3), VaccinationsPresentation.lines(tetanus.rows[0], tetanus.title).first)
        assertTrue("what was given", "Boostrix" in VaccinationsPresentation.lines(tetanus.rows[0], tetanus.title).second.orEmpty())
    }

    private companion object {
        const val LAYOUT = "/api/settings/module-list-layout"
    }
}
