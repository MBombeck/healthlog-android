package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Whose time a picker shows. */
class DatePickerZoneTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var chosen: Instant by mutableStateOf(MOMENT.minusSeconds(3600))

    /** The day and the time are the profile's. That the phone is elsewhere stands beside them, and only then. */
    @Test
    fun `a phone in another zone says whose time it is`() {
        val texts = textsOf("date-picker-away", account = "America/New_York")
        assertTrue("$texts", texts.any { it.startsWith("New York, ") || "뉴욕" in it })
        if (variant == CaptureVariant.germanLight) assertTrue("$texts", "New York, 04:41" in texts && "03:41" in texts)
    }

    @Test
    fun `where the clocks are the same nothing is said`() {
        val texts = textsOf("date-picker-home", account = "Europe/Amsterdam")
        assertTrue("$texts", texts.none { "Amsterdam" in it || "암스테르담" in it })
    }

    /** Another device moves the account to Tokyo while the form is open. */
    @Test
    fun `an open picker keeps the zone it was opened in, the next one takes the new one`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val before = ProfileTimeZoneBox.shared
        val box = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(ZoneId.of("America/New_York")) }
        ProfileTimeZoneBox.shared = box
        try {
            var isOpen by mutableStateOf(true)
            fun ComposeContentTestRule.shows(text: String) = assertEquals(text, 1, onAllNodesWithText(text).fetchSemanticsNodes().size)
            drive({ if (isOpen) DatePicker(chosen, { chosen = it }) { HLRowTitle("Zeit") } }) {
                shows("03:41")
                runOnIdle {
                    box.update(ZoneId.of("Asia/Tokyo"))
                    chosen = chosen.plusSeconds(60)
                }
                shows("03:42")
                shows("New York, 04:41")
                runOnIdle { isOpen = false }
                waitForIdle()
                runOnIdle { isOpen = true }
                shows("17:42")
            }
        } finally {
            ProfileTimeZoneBox.shared = before
        }
    }

    /** Every form of the app stands in a sheet. */
    @Test
    fun `a sheet waits for the zone of an account that had none, and keeps it`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val before = ProfileTimeZoneBox.shared
        val box = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(ZoneId.of("Europe/Berlin")) }
        ProfileTimeZoneBox.shared = box
        try {
            box.isBeingNamed.value = true
            var asked by mutableStateOf(0)
            drive({
                Sheet(true, {}) {
                    val opened = remember { HLClock.zone().id }
                    HLSheetScaffold("Titel") { Text("$opened $asked ${HLClock.zone().id}") }
                }
            }) {
                waitForIdle()
                assertEquals(0, onAllNodesWithText("Titel").fetchSemanticsNodes().size)
                runOnIdle {
                    box.update(ZoneId.of("America/New_York"))
                    box.isBeingNamed.value = false
                }
                waitForIdle()
                onNodeWithText("America/New_York 0 America/New_York").assertExists()
                runOnIdle {
                    box.isBeingNamed.value = true
                    box.update(ZoneId.of("Asia/Tokyo"))
                    asked = 1
                }
                waitForIdle()
                onNodeWithText("America/New_York 1 America/New_York").assertExists()
            }
        } finally {
            ProfileTimeZoneBox.shared = before
        }
    }

    private fun textsOf(name: String, account: String): List<String> {
        val before = ProfileTimeZoneBox.shared
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(ZoneId.of(account)) }
        try {
            return capture(name) {
                Box(Modifier.fillMaxSize().background(HLSurface.primary).padding(16.dp)) { DatePicker(chosen, { chosen = it }, latest = MOMENT) { HLRowTitle(localizedString("sleep.hypnogram.a11y.axis.time")) } }
            }.texts.map { it.text }
        } finally {
            ProfileTimeZoneBox.shared = before
        }
    }
}
