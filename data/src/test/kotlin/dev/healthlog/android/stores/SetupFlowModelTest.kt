package dev.healthlog.android.stores

import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.SetupLedger
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.screens.onboarding.SetupFlowPlan.NativeScreen
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One walk through the setup of the server. Cases of `SetupFlowModelTests`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SetupFlowModelTest {
    @Test
    fun `an answer is written, the state read again, and the next screen is the server's`() = runBlocking {
        val spy = SetupTransportSpy(listOf(setupState("sources")), ledger = SetupLedger(SetupLedger.Needs(areas = listOf("glucose"))))
        val model = SetupFlowModel(spy, includesHealthKit = true)
        assertTrue(model.begin(setupState("units"), owesDeviceScreens = false))
        assertEquals(NativeScreen.units, model.screen)
        assertEquals(listOf("glucose"), model.ledger.needs.areas)
        model.submit(SetupAnswer.Units(unitPreference = "metric", glucoseUnit = "mg/dL", timezone = "Europe/Berlin"))
        assertEquals(NativeScreen.sources, model.screen)
        assertFalse(model.isFinished)
        assertEquals(listOf("GET /api/auth/me", "PATCH answers units", "GET /api/setup"), spy.calls)
    }

    @Test
    fun `a phone without Health Connect passes the sources on the way, and nothing more`() = runBlocking {
        val spy = SetupTransportSpy(listOf(setupState("sources"), setupState("reminders")))
        val model = SetupFlowModel(spy, includesHealthKit = false)
        model.begin(setupState("units"), owesDeviceScreens = false)
        model.submit(SetupAnswer.Skipped("units"))
        assertEquals(NativeScreen.reminders, model.screen)
        assertEquals(
            listOf("GET /api/auth/me", "PATCH answers units skipped", "GET /api/setup", "PATCH answers sources skipped", "GET /api/setup"),
            spy.calls,
        )
    }

    @Test
    fun `the last answer ends the walk, and no step of the end is sent`() = runBlocking {
        val spy = SetupTransportSpy(listOf(setupState(null, status = SetupState.FlowStatus.done)))
        val model = SetupFlowModel(spy, includesHealthKit = true)
        model.begin(setupState("ai"), owesDeviceScreens = false)
        model.submit(SetupAnswer.Skipped("ai"))
        assertTrue(model.isFinished)
        assertNull(model.screen)
        assertEquals(listOf("GET /api/auth/me", "PATCH answers ai skipped", "GET /api/setup"), spy.calls)
    }

    @Test
    fun `somebody I look after ends on the page that confirms`() = runBlocking {
        val segments = listOf("you" to listOf("who", "areas", "units"), "profile" to listOf("profile"))
        val spy = SetupTransportSpy(listOf(setupState(null, segments, SetupState.FlowStatus.done)))
        val model = SetupFlowModel(spy, includesHealthKit = true)
        assertTrue(model.begin(setupState("profile", segments), owesDeviceScreens = false))
        model.submit(SetupAnswer.Confirm(managedRecordId = null))
        assertTrue(model.isFinished)
        assertEquals(listOf("GET /api/auth/me", "PATCH answers confirm", "GET /api/setup"), spy.calls)
    }

    @Test
    fun `a write that failed keeps the screen and says so`() = runBlocking {
        val model = SetupFlowModel(SetupTransportSpy(listOf(setupState("areas")), failure = HLError.Offline), includesHealthKit = true)
        model.begin(setupState("who"), owesDeviceScreens = false)
        model.submit(SetupAnswer.Who(recordTarget = "me"))
        assertEquals(NativeScreen.who, model.screen)
        assertEquals(HLError.Offline, model.error)
        assertFalse(model.isFinished || model.isWorking)
    }

    @Test
    fun `back leads to the screen before, never before the first`() = runBlocking {
        val model = SetupFlowModel(SetupTransportSpy(), includesHealthKit = true)
        model.begin(setupState("areas"), owesDeviceScreens = false)
        assertTrue(model.canGoBack)
        model.goBack()
        assertEquals(NativeScreen.who, model.screen)
        assertFalse(model.canGoBack)
    }

    @Test
    fun `without a screen of this app the walk does not begin`() = runBlocking {
        val future = setupState("consent-2027", listOf("you" to listOf("who"), "legal" to listOf("consent-2027")))
        val model = SetupFlowModel(SetupTransportSpy(), includesHealthKit = true)
        assertFalse(model.begin(future, owesDeviceScreens = false))
        assertNull(model.screen)
    }
}
