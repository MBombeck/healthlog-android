package dev.healthlog.android.screens.vaccinations

import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Chosen, the longest name moves under the title of its row. The app stood still from then on: the layout of that frame never came to an end. */
class VaccineAtRestTest(private val variant: CaptureVariant) : HealthRecordCapture(variant) {
    @Before
    fun once() = assumeTrue(variant == CaptureVariant.englishDark)

    @Test
    fun `the form comes to rest under the longest name`() {
        page("harness-longest-vaccine", MoreRoute.vaccinations) {
            press("vaccinations.toolbar.add")
            tap("vaccinations.field.vaccine")
            waitForText("Reiseimpfung")
            mainClock.autoAdvance = false
            onAllNodesWithText("MMRV", substring = true).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            mainClock.advanceTimeBy(2_000)
            val pending = onAllNodes(isRoot()).fetchSemanticsNodes().count { (it.root as ViewRootForTest).hasPendingMeasureOrLayout }
            assertEquals(0, pending)
            mainClock.autoAdvance = true
        }
    }
}
