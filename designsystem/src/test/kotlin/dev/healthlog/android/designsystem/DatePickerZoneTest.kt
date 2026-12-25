package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertTrue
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
