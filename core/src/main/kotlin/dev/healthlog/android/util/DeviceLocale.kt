package dev.healthlog.android.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * `Locale.current` where a clock is written. iOS keeps the 12 or 24 hours a
 * phone is set to inside its locale. Android keeps that switch apart, so the
 * app reads it each time it comes to the front.
 */
object DeviceLocale {
    /** Null: the phone counts the hours as its language does. */
    var uses24HourClock: Boolean? by mutableStateOf(null)

    val current: Locale get() = clock(Locale.getDefault())

    /** [language] with the hours of this phone. */
    fun clock(language: Locale): Locale = when (uses24HourClock) {
        null -> language
        true -> language.countingHours("h23")
        false -> language.countingHours("h12")
    }
}

/** The same language with only the hours pinned. `h23` calls midnight 00:00, never 24:00. */
fun Locale.countingHours(cycle: String): Locale = Locale.Builder().setLocale(this).setUnicodeLocaleKeyword("hc", cycle).build()
