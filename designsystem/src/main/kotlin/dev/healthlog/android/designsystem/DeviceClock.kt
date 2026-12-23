package dev.healthlog.android.designsystem

import android.content.Context
import android.provider.Settings
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/**
 * The switch "Use 24-hour format" of the phone for `DeviceLocale`. Null where
 * it says what the language does anyway: iOS too only stores what differs, and
 * a few languages write a clock differently once its hours were asked for.
 */
fun Context.hourSwitch(language: Locale = Locale.getDefault()): Boolean? {
    val chosen = when (Settings.System.getString(contentResolver, Settings.System.TIME_12_24)) {
        "24" -> true
        "12" -> false
        else -> return null
    }
    val oneInTheAfternoon = LocaleFormats.current.date(Instant.ofEpochSecond(13 * 3600L), "jm", language, ZoneOffset.UTC)
    return chosen.takeIf { it != "13" in oneInTheAfternoon }
}
