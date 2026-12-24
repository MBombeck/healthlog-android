package dev.healthlog.android.stores

import dev.healthlog.android.util.InMemoryUserDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WellnessCardVisibilityStoreTests {
    private val defaults = InMemoryUserDefaults()

    @Test
    fun `nothing is hidden at first, a hidden card stays hidden over a restart, and the next account sees them all`() {
        val store = WellnessCardVisibilityStore(defaults)
        assertFalse(store.isHidden("FITNESS_AGE"))
        store.hide("FITNESS_AGE")
        store.hide("STRESS_SCORE")
        store.show("STRESS_SCORE")
        assertEquals(setOf("FITNESS_AGE"), WellnessCardVisibilityStore(defaults).hiddenIDs)
        store.clearOnLogout()
        assertTrue(store.hiddenIDs.isEmpty())
        assertTrue(WellnessCardVisibilityStore(defaults).hiddenIDs.isEmpty())
    }
}
