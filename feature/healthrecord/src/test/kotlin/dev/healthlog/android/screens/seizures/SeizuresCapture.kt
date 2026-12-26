package dev.healthlog.android.screens.seizures

import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.touch
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Assert.assertTrue
import org.junit.Test

/** The diary of seizures with its timer, one seizure, the types and the forms. */
class SeizuresCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.seizures

    @Test
    fun diary() {
        page("seizures", route) { waitForTag("seizures.list.row") }
    }

    @Test
    fun diaryEnd() {
        page("seizures-end", route) { show("seizures.list.row") }
    }

    @Test
    fun diaryEmpty() {
        page("seizures-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { waitForTag("seizures.list.empty") }
    }

    @Test
    fun diaryOff() {
        page("seizures-off", route, HealthRecordWorld(HealthRecordWorld.Mode.off)) { world -> waitFor { world.container.seizuresStore.isDisabled } }
    }

    @Test
    fun diaryFailed() {
        page("seizures-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) { world -> waitFor { world.container.seizuresStore.lastError != null } }
    }

    @Test
    fun timerPastTheThreshold() {
        page("seizures-timer", route) { world ->
            waitForTag("seizures.list.row")
            runOnIdle { world.container.seizuresStore.startTimer(at = MOMENT.minusSeconds(361)) }
            waitForTag("seizures.quick.threshold")
        }
    }

    /** The number is that of the country the phone is in, whatever language it speaks. */
    @Test
    fun timerAbroad() {
        val screen = page("seizures-timer-abroad", route, HealthRecordWorld(network = "de")) { world ->
            waitForTag("seizures.list.row")
            runOnIdle { world.container.seizuresStore.startTimer(at = MOMENT.minusSeconds(361)) }
            show("seizures.quick.call")
        }
        val call = screen.elements.single { it.id == "seizures.quick.call" }
        assertTrue("$call", "112" in call.label.orEmpty())
        assertTrue(screen.texts.none { "911" in it.text || "119" in it.text })
    }

    @Test
    fun timerWhereTheCountryIsUnknown() {
        val screen = page("seizures-timer-nowhere", route, HealthRecordWorld(network = "tv")) { world ->
            waitForTag("seizures.list.row")
            runOnIdle { world.container.seizuresStore.startTimer(at = MOMENT.minusSeconds(361)) }
            show("seizures.quick.callLocal")
        }
        assertTrue(screen.elements.none { it.id == "seizures.quick.call" })
    }

    @Test
    fun timerRecorded() {
        page("seizures-recorded", route) { world ->
            waitForTag("seizures.list.row")
            runOnIdle { world.container.seizuresStore.startTimer(at = MOMENT.minusSeconds(95)) }
            tap("seizures.quick.stop")
            waitForTag("seizures.quick.addDetails")
        }
    }

    @Test
    fun timerThatWasNotSaved() {
        page("seizures-timer-unsaved", route) { world ->
            waitForTag("seizures.list.row")
            runOnIdle { world.container.seizuresStore.startTimer(at = MOMENT.minusSeconds(95)) }
            world.mode = HealthRecordWorld.Mode.broken
            tap("seizures.quick.stop")
            waitFor { world.container.seizuresStore.lastError != null }
        }
    }

    @Test
    fun event() {
        page("seizure", route) {
            tap("seizures.list.row")
            waitForTag("seizures.detail")
        }
    }

    @Test
    fun eventEnd() {
        page("seizure-end", route) {
            tap("seizures.list.row")
            show("seizures.rescue.add")
        }
    }

    @Test
    fun eventUnknown() {
        page("seizure-unknown", SeizureEventRoute("gone")) { waitForTag("seizures.detail.notFound") }
    }

    @Test
    fun eventNew() {
        page("seizure-new", route) {
            waitForTag("seizures.list.row")
            press("seizures.toolbar.add")
            waitForTag("seizures.sheet.type")
        }
    }

    @Test
    fun rescueDose() {
        page("seizure-rescue", route) {
            tap("seizures.list.row")
            touch("seizures.rescue.add")
            waitForTag("hl.sheet.confirm")
        }
    }

    @Test
    fun types() {
        page("seizure-types", route) {
            waitForTag("seizures.list.row")
            press("seizures.toolbar.more")
            press("seizures.toolbar.types")
            waitForTag("seizures.types.row")
        }
    }

    @Test
    fun typeEdit() {
        page("seizure-type", route) {
            waitForTag("seizures.list.row")
            press("seizures.toolbar.more")
            press("seizures.toolbar.types")
            tap("seizures.types.row")
            waitForTag("hl.sheet.confirm")
        }
    }

    @Test
    fun rule() {
        page("seizure-rule", route) {
            waitForTag("seizures.list.row")
            press("seizures.toolbar.more")
            press("seizures.toolbar.rule")
            waitForTag("seizures.rule.count")
        }
    }

    @Test
    fun typePlan() {
        page("seizure-type-plan", route) {
            waitForTag("seizures.list.row")
            press("seizures.toolbar.more")
            press("seizures.toolbar.types")
            tap("seizures.types.row")
            show("seizures.types.rescueDose")
        }
    }
}
