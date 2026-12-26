package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeStack
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitForText
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Assume.assumeTrue
import org.junit.Test

/** From `DashboardQuickActionsTests.swift`. Its first case is a way of iOS alone, the control centre and the shortcuts. */
class DashboardQuickActionsTests(private val variant: CaptureVariant) : HomeCapture(variant) {
    @Test
    fun `the row at the foot opens the choice of the tiles`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val world = HomeWorld()
        drive({ HomeStack(world.container) }) {
            tap("dashboard.quickAction.customize")
            waitForText("tiles")
        }
    }
}
