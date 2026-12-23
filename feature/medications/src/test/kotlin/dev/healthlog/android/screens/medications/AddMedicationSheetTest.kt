package dev.healthlog.android.screens.medications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The form under the finger: every control does what it says, and the sheet goes when, and only when, it may. */
class AddMedicationSheetTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val server = FormServer()
    private lateinit var state: AddMedicationSheetState
    private var saves = 0
    private var dismissals = 0

    private fun run(prepare: AddMedicationSheetState.() -> Unit = {}, steps: ComposeContentTestRule.() -> Unit) {
        assumeTrue(variant == CaptureVariant.germanLight)
        capture("add-medication-test", before = steps) {
            var isShown by remember { mutableStateOf(true) }
            val store = remember { server.store() }
            state = remember {
                AddMedicationSheetState().apply {
                    onAppear()
                    prepare()
                }
            }
            Sheet(isShown, {
                dismissals += 1
                isShown = false
            }) { AddMedicationSheet({ saves += 1 }, store, state) }
        }
    }

    private val filled: AddMedicationSheetState.() -> Unit = {
        name = "Ozempic"
        dose = "1 mg"
    }

    private fun ComposeContentTestRule.name() = onNodeWithContentDescription(localized("med.form.name.placeholder"))
    private fun ComposeContentTestRule.dose() = onNodeWithContentDescription(localized("med.form.dose.placeholder"))
    private fun ComposeContentTestRule.confirm() = onNodeWithTag("hl.sheet.confirm")

    /** The save runs on another thread and comes back to this one, which has to look for it. */
    private fun ComposeContentTestRule.until(condition: () -> Boolean) = waitUntil(10_000) {
        waitForIdle()
        condition()
    }

    /** An entry of the open menu, which may have to be scrolled to. */
    private fun ComposeContentTestRule.choose(text: String) = onNodeWithText(text).performScrollTo().performClick()
    private fun ComposeContentTestRule.tap(key: String) = onAllNodesWithText(localized(key)).onFirst().performScrollTo().performClick()
    private fun ComposeContentTestRule.menu(key: String) = onNodeWithContentDescription(localized(key)).performScrollTo().performClick()

    @Test
    fun `the keyboard goes from the name to the dose and away`() = run {
        name().assertIsFocused().performTextInput("Ozempic")
        name().performImeAction()
        dose().assertIsFocused().performTextInput("1 mg")
        dose().performImeAction()
        dose().assertIsNotFocused()
        assertNull(state.focusedField)
        assertEquals("Ozempic" to "1 mg", state.name to state.dose)
    }

    @Test
    fun `touching the rhythm puts the keyboard away`() = run {
        name().assertIsFocused()
        menu("med.schedule.cadence.label")
        waitForIdle()
        assertNull(state.focusedField)
        name().assertIsNotFocused()
    }

    @Test
    fun `a filled form is sent once and closes`() = run {
        confirm().assertIsNotEnabled()
        name().performTextInput("Ozempic")
        dose().performTextInput("1 mg")
        confirm().assertIsEnabled().performClick()
        until { dismissals == 1 }
        assertEquals(1 to 1, server.created.size to saves)
        assertEquals("Ozempic", server.created.single().getValue("name").jsonPrimitive.content)
    }

    @Test
    fun `a refusal stands in the form and nothing is lost`() {
        server.refusal = HLError.Server(422, "medication.invalid", "No such dose")
        run(filled) {
            confirm().performClick()
            until { state.saveError != null }
            waitForIdle()
            onNode(hasContentDescription(checkNotNull(state.saveError).userFacingDescription, substring = true)).performScrollTo()
            assertEquals(0 to 0, dismissals to saves)
            assertEquals("Ozempic", state.name)
            // The second try goes through and takes the message away.
            server.refusal = null
            confirm().assertIsEnabled().performClick()
            until { dismissals == 1 }
            assertNull(state.saveError)
        }
    }

    @Test
    fun `unsaved input is asked for, an untouched form is not`() = run {
        name().performTextInput("O")
        onNodeWithTag("hl.sheet.close").performClick()
        onNodeWithText(localized("form.discard.confirm.keep")).performClick()
        waitForIdle()
        assertEquals(0, dismissals)
        state.name = ""
        waitForIdle()
        onNodeWithTag("hl.sheet.close").performClick()
        waitForIdle()
        assertEquals(1, dismissals)
    }

    @Test
    fun `the rhythm from the menu brings its rows and its rules`() = run(filled) {
        menu("med.schedule.cadence.label")
        choose(localized("med.schedule.cadence.kind.cyclic"))
        waitForIdle()
        assertEquals(CadenceKind.cyclic, state.cadenceKind)
        val plus = onAllNodesWithContentDescription("Erhöhen")
        plus[0].performScrollTo().performClick()
        plus[1].performClick()
        waitForIdle()
        assertEquals(4 to 2, state.cadenceSub.cyclicOnWeeks to state.cadenceSub.cyclicOffWeeks)

        menu("med.schedule.cadence.label")
        choose(localized("med.schedule.cadence.kind.weekdays"))
        onNodeWithContentDescription(localized("med.schedule.weekday.long.wed")).performClick()
        onNodeWithContentDescription(localized("med.schedule.weekday.long.mon")).performClick()
        waitForIdle()
        assertEquals("FREQ=WEEKLY;BYDAY=WE", MedicationCadenceLogic.encode(state.cadenceKind, state.cadenceSub).rrule)

        menu("med.schedule.cadence.label")
        choose(localized("med.schedule.cadence.kind.asNeeded"))
        waitForIdle()
        onAllNodesWithText(localized("med.schedule.times.header")).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        assertTrue(state.isValid)
    }

    @Test
    fun `a finger that stays on the plus goes on counting`() = run({ onCadenceKind(CadenceKind.rolling) }) {
        val plus = onNodeWithContentDescription("Erhöhen").performScrollTo()
        plus.performTouchInput { down(center) }
        mainClock.advanceTimeBy(1_050)
        plus.performTouchInput { up() }
        waitForIdle()
        assertEquals(7 + 6, state.cadenceSub.rollingDays)
        plus.performClick()
        waitForIdle()
        assertEquals(7 + 7, state.cadenceSub.rollingDays)
    }

    @Test
    fun `times come and go by their row`() = run {
        repeat(2) { tap("med.schedule.times.add") }
        waitForIdle()
        assertEquals(3, state.times.size)
        val last = state.times[2].id
        onAllNodesWithContentDescription(localized("Remove time"))[1].performScrollTo().performClick()
        waitForIdle()
        assertEquals(2, state.times.size)
        assertEquals(last, state.times[1].id)
        onAllNodesWithContentDescription(localized("Remove time")).onFirst().performClick()
        waitForIdle()
        assertEquals("the last one has no minus", 0, onAllNodesWithContentDescription(localized("Remove time")).fetchSemanticsNodes().size)
    }

    @Test
    fun `an end before the start is said and not sent`() = run(filled) {
        tap("med.schedule.course.noEndDate")
        waitForIdle()
        assertEquals(Instant.parse("2026-11-30T00:00:00Z"), state.endsOn)
        // The first capsule is the start.
        onAllNodesWithText("30. Nov. 2026").onFirst().performScrollTo().performClick()
        onNodeWithContentDescription("Nächster Monat").performClick()
        onNodeWithContentDescription("Dienstag, 1. Dezember").performClick()
        waitForIdle()
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), state.startsOn)
        assertFalse(state.isValid)
        onNode(hasContentDescription(localized("med.schedule.course.invalidRange"), substring = true)).assertExists()
    }

    @Test
    fun `a single dose keeps its end on its start`() = run({ filled(); onCadenceKind(CadenceKind.oneShot) }) {
        onNode(hasText("30. Nov. 2026")).performScrollTo().performClick()
        onNodeWithContentDescription("Freitag, 20. November").performClick()
        waitForIdle()
        assertEquals(state.startsOn, state.endsOn)
        assertEquals(Instant.parse("2026-11-20T00:00:00Z"), state.startsOn)
    }

    @Test
    fun `the optional rows unfold and each one changes its value`() = run(filled) {
        onNodeWithTag("med.add.advanced").performScrollTo().performClick()
        waitForIdle()
        assertTrue(state.showAdvanced)
        menu("Category")
        choose(localized("medications.categoryDiabetes"))
        menu("Class")
        choose("GLP-1")
        menu("med.schedule.advanced.deliveryForm.label")
        choose(localized("med.schedule.deliveryForm.injection"))
        waitForIdle()
        tap("med.injection.track.toggle")
        waitForIdle()
        tap("med.injection.site.arm_left")
        onNodeWithContentDescription(localized("med.form.dosesPerUnit.label")).performScrollTo().performTextInput("4")
        menu("med.form.unitsPerDose.label")
        choose("½")
        tap("Notifications")
        tap("med.schedule.advanced.grace.toggle")
        waitForIdle()
        confirm().performClick()
        until { dismissals == 1 }
        val body = server.created.single()
        val sent = listOf("category", "treatmentClass", "deliveryForm", "trackInjectionSites", "dosesPerUnit", "unitsPerDose", "notificationsEnabled")
            .joinToString { body.getValue(it).jsonPrimitive.content }
        assertEquals("DIABETES, GLP1, INJECTION, true, 4, 0.5, false", sent)
        assertFalse("UPPER_ARM_LEFT" in body.getValue("allowedInjectionSites").toString())
        assertEquals(true to 60, state.graceEnabled to state.graceMinutes)
    }
}
