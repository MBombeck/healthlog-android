package dev.healthlog.android.screens.documents

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.iso8601WithFractional
import java.time.ZoneOffset
import java.util.Locale

object DocumentFormat {
    private val units = listOf("B", "KB", "MB", "GB", "TB")

    /** "12 MB", "1.5 GB" */
    fun bytes(byteCount: Long, locale: Locale = Locale.getDefault()): String {
        var size = maxOf(0L, byteCount).toDouble()
        var unit = 0
        while (size >= 1024 && unit < units.lastIndex) {
            size /= 1024
            unit += 1
        }
        val number = LocaleFormats.current.number(size, 0, if (unit == 0 || size >= 100) 0 else 1, locale)
        return "$number ${units[unit]}"
    }

    /** A plain day is the same everywhere, a moment is read in the zone of the account. */
    fun mediumDate(raw: String): String {
        if (raw.length == 10) return calendarDate(raw)
        return iso8601WithFractional(raw)?.let { HLDateFormat.date(it) } ?: raw
    }

    /** `HLDateFormat.calendarDate(_:)`: the day the text names, in every zone. */
    fun calendarDate(raw: String): String = CalendarDate.components(raw)?.let { HLDateFormat.date(it.atStartOfDay(ZoneOffset.UTC).toInstant(), timeZone = ZoneOffset.UTC) } ?: raw
}

// omitted: dateKey, instant, isRecentlyUploaded, isProcessing, hasProcessingDocument, recentUploadWindow: the list of the vault, which comes with the documents
