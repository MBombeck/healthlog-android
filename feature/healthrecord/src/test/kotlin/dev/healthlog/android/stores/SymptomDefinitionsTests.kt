package dev.healthlog.android.stores

import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The person's own list of symptoms. How a move is counted out stands in SymptomOrderTests of :core. */
class SymptomDefinitionsTests : HealthRecordTest() {
    private val world = HealthRecordWorld()
    private val route = "/api/symptoms/definitions"
    private var write = 200 to """{"data":{"id":"new","label":"Neu","deleted":true},"error":null}"""
    private var read = 200 to """{"data":{"definitions":[{"id":"a","label":"Aura","icon":"Zap","sortOrder":0,"isActive":true,"code":null},
        {"id":"b","label":"Fieber","icon":null,"sortOrder":3,"isActive":true,"code":"FEVER"},
        {"id":"c","label":"Schwindel","icon":null,"sortOrder":5,"isActive":false,"code":null}],"limit":30},"error":null}"""

    @After
    fun close() = world.close()

    private fun onStore(body: suspend (SymptomDefinitionsStore) -> Unit) {
        world.handler = { method, path, _ -> if (!path.startsWith(route)) null else if (method == "GET") read else write }
        val store = SymptomDefinitionsStore(SymptomEventsRepository(world.container.api), offReason = { "off" })
        onMain {
            store.load()
            body(store)
        }
    }

    private fun writes() = world.asked.filter { it.path.startsWith(route) && it.method != "GET" }.map { "${it.method} ${it.path.removePrefix(route)}" }

    @Test
    fun `shown and hidden ones stand apart, in the order of the server`() = onStore { store ->
        assertEquals(SymptomDefinitionsStore.State.Loaded, store.state)
        assertEquals(listOf("a", "b"), store.shown.map { it.id })
        assertEquals(listOf("c"), store.hidden.map { it.id })
        assertEquals(listOf(false, true, false), store.definitions.map { it.isBuiltIn })
    }

    @Test
    fun `every change goes to its route, and one that changes nothing goes nowhere`() = onStore { store ->
        assertNull(store.create(label = "Neu", icon = "Tag"))
        assertNull(store.update(store.shown[0], label = "Aura", icon = "Zap"))
        store.setShown(store.shown[0], isActive = false)
        store.move(store.shown[0], by = 1)
        store.move(store.shown[0], by = -1)
        store.delete(store.hidden[0])
        assertEquals(listOf("POST ", "PATCH /a", "PATCH /a", "PATCH /b", "DELETE /c"), writes().map { it.substringBefore('?') })
        assertNull(store.mutationError)
    }

    @Test
    fun `at the limit it says to hide one, and the list stays`() = onStore { store ->
        write = 422 to """{"data":null,"error":"Symptom limit reached (30)","meta":{"errorCode":"symptoms.definition.limitReached","limit":30}}"""
        assertEquals(localized("symptoms.manage.limitReached"), store.create(label = "Neu", icon = "Tag"))
        assertEquals(2, store.shown.size)
        read = 500 to """{"data":null,"error":"down"}"""
        store.load()
        assertEquals("a failed read keeps what is on the page", SymptomDefinitionsStore.State.Loaded, store.state)
        assertEquals(2, store.shown.size)
    }

    @Test
    fun `where the area is off the page says why`() {
        read = 403 to """{"data":null,"error":"no"}"""
        onStore { store -> assertEquals(SymptomDefinitionsStore.State.Disabled("off"), store.state) }
    }
}
