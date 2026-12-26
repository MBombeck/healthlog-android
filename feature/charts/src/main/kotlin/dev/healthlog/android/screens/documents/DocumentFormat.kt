package dev.healthlog.android.screens.documents

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.iso8601WithFractional
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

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

    /** The day a document is filed under. */
    fun dateKey(raw: String): String = raw.take(10)

    /** A moment, or a plain day at noon. */
    fun instant(raw: String): Instant? = iso8601WithFractional(raw) ?: CalendarDate.components(raw)?.atTime(12, 0)?.toInstant(ZoneOffset.UTC)

    // MARK: - Processing window

    /**
     * How long a fresh document counts as "still being read". The server says
     * nothing when it is done, and for some files it never is: past this the row
     * is quiet and the list stops asking.
     */
    val recentUploadWindow: Duration = 3.minutes

    fun isRecentlyUploaded(createdAt: String, now: Instant = HLClock.now()): Boolean {
        val created = instant(createdAt) ?: return false
        val age = (now.toEpochMilli() - created.toEpochMilli()).milliseconds
        return age >= Duration.ZERO && age < recentUploadWindow
    }

    fun isProcessing(document: InboundDocument, now: Instant = HLClock.now()): Boolean = !document.hasContentIndex && isRecentlyUploaded(document.createdAt, now)

    fun hasProcessingDocument(documents: List<InboundDocument>, now: Instant = HLClock.now()): Boolean = documents.any { isProcessing(it, now) }
}
