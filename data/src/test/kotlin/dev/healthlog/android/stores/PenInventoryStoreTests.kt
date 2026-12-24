package dev.healthlog.android.stores

import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.PenInventoryStore
import dev.healthlog.android.util.HLClock
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pens on the phone: begun, still closed, used up. */
class PenInventoryStoreTests : StoreTest() {
    private fun store() = PenInventoryStore("med-1", GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)))

    private suspend fun PenInventoryStore.add(name: String, isBegun: Boolean = false, dispensedAt: Instant = HLClock.now()) {
        assertNull(add(manufacturer = name, doseStrength = "1 mg", dispensedAt = dispensedAt, firstUsedAt = HLClock.now().takeIf { isBegun }, notes = null))
    }

    @Test
    fun `none at all`() = onMain {
        val store = store()
        store.load()
        assertTrue(store.pens.isEmpty())
        assertNull(store.activePen)
        assertEquals(0, store.unopenedCount)
        assertTrue(store.finishedPens.isEmpty())
    }

    @Test
    fun `the newest first`() = onMain {
        val store = store()
        store.add("Old", dispensedAt = Instant.ofEpochSecond(1_700_000_000))
        store.add("New", dispensedAt = Instant.ofEpochSecond(1_800_000_000))
        assertEquals(listOf("New", "Old"), store.pens.map { it.manufacturer })
        store.load()
        assertEquals(listOf("New", "Old"), store.pens.map { it.manufacturer })
    }

    @Test
    fun `one begun, two closed, one used up`() = onMain {
        val store = store()
        store.add("Active", isBegun = true)
        store.add("Stock 1")
        store.add("Stock 2")
        store.add("Finished", isBegun = true)
        assertTrue(store.markFinished(id = store.pens.first { it.manufacturer == "Finished" }.id))
        assertEquals("Active", store.activePen?.manufacturer)
        assertEquals(2, store.unopenedCount)
        assertEquals(listOf("Finished"), store.finishedPens.map { it.manufacturer })
        assertTrue(store.markFinished(id = checkNotNull(store.activePen).id))
        assertNull(store.activePen)
    }

    @Test
    fun `one goes`() = onMain {
        val store = store()
        store.add("X")
        assertTrue(store.delete(id = store.pens.single().id))
        assertTrue(store.pens.isEmpty())
    }
}
