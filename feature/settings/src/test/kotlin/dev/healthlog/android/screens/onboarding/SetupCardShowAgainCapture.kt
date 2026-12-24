package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Test

/** The row of the account page that brings the hidden setup card back, as it is and after the server refused. */
class SetupCardShowAgainCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    @Test
    fun rows() {
        val screen = capture("setup-card-show-again") {
            HLPage {
                HLCard(layout = HLCardLayout.rows) {
                    SetupCardShowAgainRow {}
                    SetupCardShowAgainRow(failed = true) {}
                }
            }
        }
        assertEquals(2, screen.elements.count { it.id == "settings.account.showSetupCardRow" })
    }
}
