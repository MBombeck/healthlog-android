package dev.healthlog.android.app

import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.testing.guards.compiledClasses
import dev.healthlog.android.testing.guards.intolerantEnums
import dev.healthlog.android.testing.guards.storesWithoutLogout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules for every module at once; the app is the only one that sees them all. */
class GuardsTest {
    private val classes = compiledClasses("dev.healthlog.android").filterNot { ".testing." in it.name }

    /** Stores that keep their content when an account leaves, each with its reason. */
    private val survivesLogout = mapOf(
        "AuthStore" to "it is the one that signs out, and ends as nobody",
        "OnboardingDraftStore" to "what was typed before the sign-in; the next setup begins with resetOnboarding",
        "OutboxStore" to "unsent writes wait for their owner; OutboxQueue.clearAll empties it when nobody will come back",
        "AndroidKeychainStore" to "AuthService takes the credentials out; the id of the device stays",
    )

    /** Enums that may throw on a new value, each with its reason. */
    private val mayThrow = mapOf(
        "Kind" to "ChartContextMedicationMark: a mark of a kind nobody can draw drops alone, as on iOS",
        "Phase" to "ChartContextCyclePhase: the same",
    )

    @Test
    fun `account-wipe, every store takes part in the logout`() =
        assertEquals(emptyList<String>(), storesWithoutLogout(classes, LogoutClearable::class.java, survivesLogout))

    @Test
    fun `tolerant, no enum from the server throws on a new value`() =
        assertEquals(emptyList<String>(), intolerantEnums(classes).filter { it.substringAfterLast(' ') !in mayThrow })

    @Test
    fun `the guards see the classes of all modules`() {
        val names = classes.map { it.name }
        assertTrue("$names", "dev.healthlog.android.models.MedicationDoseHistoryRow" in names)
        assertTrue("$names", LogoutClearable::class.java.name in names)
    }

    /** The chart on the whole screen lets the phone turn. A new activity would close it in that moment. */
    @Test
    fun `turning the phone keeps the open page`() {
        val handled = Regex("configChanges=\"([^\"]+)\"").find(File("src/main/AndroidManifest.xml").readText())?.groupValues?.get(1).orEmpty().split("|")
        assertTrue("$handled", handled.containsAll(listOf("orientation", "screenSize", "smallestScreenSize", "screenLayout")))
    }
}
