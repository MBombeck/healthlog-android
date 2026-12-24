package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.models.SetupState
import dev.healthlog.android.screens.onboarding.SetupFlowPlan.NativeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the setup resumes, in the order the server gives. Cases of `SetupFlowPlanTests`. */
class SetupFlowPlanTest {
    private val withCoach = listOf("you" to listOf("who", "areas", "units"), "sources" to listOf("sources"), "reminders" to listOf("reminders"), "ai" to listOf("ai"))
    private val withoutCoach = withCoach.dropLast(1)

    private fun person(
        current: String?,
        segments: List<Pair<String, List<String>>> = withCoach,
        planned: Boolean = true,
        status: SetupState.FlowStatus = SetupState.FlowStatus.pending,
    ) = SetupState.Person(
        status = status,
        currentStep = current,
        segments = segments.map { (id, screens) -> SetupState.Segment(id, screens.map { SetupState.Screen(it, SetupState.ScreenStatus.pending) }) },
        planned = planned,
    )

    private fun entry(person: SetupState.Person, healthKit: Boolean = true, owes: Boolean = false) =
        SetupFlowPlan.entryScreen(person, includesHealthKit = healthKit, owesDeviceScreens = owes)

    @Test
    fun `the walk begins on the current step of the server`() {
        for (screen in NativeScreen.entries) assertEquals(screen, entry(person(screen.rawValue, withCoach + ("profile" to listOf("profile")))))
    }

    @Test
    fun `a screen this phone still owes comes first, and one ahead never moves the start back`() {
        assertEquals(NativeScreen.sources, entry(person("ai"), owes = true))
        assertEquals(NativeScreen.reminders, entry(person("ai"), healthKit = false, owes = true))
        assertEquals(NativeScreen.ai, entry(person("ai")))
        assertEquals(NativeScreen.units, entry(person("units"), owes = true))
    }

    @Test
    fun `an unknown screen is skipped, and nothing is written for it`() {
        val person = person("consent-2027", listOf("you" to listOf("who", "consent-2027", "areas"), "sources" to listOf("sources")))
        assertEquals(SetupFlowPlan.Mapping.Skipped, SetupFlowPlan.mapping("consent-2027", includesHealthKit = true))
        assertEquals(NativeScreen.areas, entry(person))
        assertEquals(NativeScreen.areas, SetupFlowPlan.nextScreen(after = NativeScreen.who, person = person, includesHealthKit = true))
        assertEquals(NativeScreen.who, SetupFlowPlan.previousScreen(before = NativeScreen.areas, person = person, includesHealthKit = true))
        assertEquals(emptyList<String>(), SetupFlowPlan.passedScreens(after = NativeScreen.who, person = person, includesHealthKit = true))
        assertNull(entry(person("consent-2027", listOf("legal" to listOf("consent-2027")))))
    }

    @Test
    fun `profile and ai show only when the server lists them`() {
        fun next(after: NativeScreen, person: SetupState.Person) = SetupFlowPlan.nextScreen(after, person, includesHealthKit = true)
        assertNull(next(NativeScreen.reminders, person("reminders", withoutCoach)))
        assertEquals(NativeScreen.ai, next(NativeScreen.reminders, person("reminders")))
        assertNull(next(NativeScreen.ai, person("reminders")))
        val managed = person("profile", listOf("you" to listOf("who", "areas", "units"), "profile" to listOf("profile")))
        assertEquals(NativeScreen.profile, next(NativeScreen.units, managed))
        assertNull(next(NativeScreen.profile, managed))
        assertEquals(NativeScreen.profile, entry(managed))
    }

    @Test
    fun `a phone without Health Connect passes the sources on the ledger`() {
        val person = person("units")
        assertEquals(SetupFlowPlan.Mapping.Passed, SetupFlowPlan.mapping("sources", includesHealthKit = false))
        assertEquals(NativeScreen.reminders, SetupFlowPlan.nextScreen(NativeScreen.units, person, includesHealthKit = false))
        assertEquals(listOf("sources"), SetupFlowPlan.passedScreens(NativeScreen.units, person, includesHealthKit = false))
        assertEquals(emptyList<String>(), SetupFlowPlan.passedScreens(NativeScreen.units, person, includesHealthKit = true))
    }

    @Test
    fun `the progress is the segments of the server`() {
        val person = person("who")
        fun fractions(current: NativeScreen?) = SetupFlowPlan.progress(person, current).map { it.fraction }
        assertEquals(listOf("you", "sources", "reminders", "ai"), SetupFlowPlan.progress(person, NativeScreen.who).map { it.id })
        assertEquals(listOf(1.0 / 3.0, 0.0, 0.0, 0.0), fractions(NativeScreen.who))
        assertEquals(listOf(1.0, 0.0, 0.0, 0.0), fractions(NativeScreen.units))
        assertEquals(listOf(1.0, 1.0, 1.0, 0.0), fractions(NativeScreen.reminders))
        assertEquals(SetupFlowPlan.Position(3, 4), SetupFlowPlan.position(person, NativeScreen.reminders))
    }

    @Test
    fun `the server says who walks the flow, whatever the app itself read`() {
        for (complete in listOf(true, false, null)) {
            assertTrue(SetupFlowPlan.walksServerFlow(person("who", planned = false), firstRunOwed = true, accountSetupComplete = complete))
            assertFalse(SetupFlowPlan.walksServerFlow(person("who", planned = false), firstRunOwed = false, accountSetupComplete = complete))
            assertFalse(SetupFlowPlan.walksServerFlow(person("reminders"), firstRunOwed = false, accountSetupComplete = complete))
        }
        // Nothing to resume on is nothing to walk, also when it is owed.
        assertFalse(SetupFlowPlan.walksServerFlow(person(null, status = SetupState.FlowStatus.done), firstRunOwed = true, accountSetupComplete = false))
    }

    @Test
    fun `without a word of the server a planned flow resumes, and an older account is not sent back`() {
        assertTrue(SetupFlowPlan.walksServerFlow(person("reminders"), firstRunOwed = null, accountSetupComplete = true))
        assertTrue(SetupFlowPlan.walksServerFlow(person("reminders"), firstRunOwed = null, accountSetupComplete = null))
        val unplanned = person("who", planned = false)
        assertTrue(SetupFlowPlan.walksServerFlow(unplanned, firstRunOwed = null, accountSetupComplete = false))
        assertFalse(SetupFlowPlan.walksServerFlow(unplanned, firstRunOwed = null, accountSetupComplete = true))
        assertFalse(SetupFlowPlan.walksServerFlow(unplanned, firstRunOwed = null, accountSetupComplete = null))
    }
}
