package dev.healthlog.android.app

import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.testing.guards.compiledClasses
import dev.healthlog.android.testing.guards.intolerantEnums
import dev.healthlog.android.testing.guards.storesWithoutLogout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules for every module at once; the app is the only one that sees them all. */
class GuardsTest {
    private val classes = compiledClasses("dev.healthlog.android").filterNot { ".testing." in it.name }

    /** Stores that keep their content when an account leaves, each with its reason. */
    private val survivesLogout = mapOf<String, String>()

    /** Enums that may throw because no server fills them, each with its reason. */
    private val onlyWrittenByTheApp = mapOf<String, String>()

    @Test
    fun `account-wipe, every store takes part in the logout`() =
        assertEquals(emptyList<String>(), storesWithoutLogout(classes, LogoutClearable::class.java, survivesLogout))

    @Test
    fun `tolerant, no enum from the server throws on a new value`() =
        assertEquals(emptyList<String>(), intolerantEnums(classes).filter { it.substringAfterLast(' ') !in onlyWrittenByTheApp })

    @Test
    fun `the guards see the classes of all modules`() {
        val names = classes.map { it.name }
        assertTrue("$names", "dev.healthlog.android.models.MedicationDoseHistoryRow" in names)
        assertTrue("$names", LogoutClearable::class.java.name in names)
    }
}
