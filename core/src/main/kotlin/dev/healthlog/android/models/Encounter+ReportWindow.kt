package dev.healthlog.android.models

import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The days a report for a visit covers, as the server resolved them. The app chooses none of them. */
@ConsistentCopyVisibility
data class ReportWindow private constructor(val from: String, val to: String) {
    data class Interval(val start: Instant, val end: Instant)

    /** From the start of the first day to the end of the last, and never beyond now: a report cannot hold what was not measured yet. */
    fun interval(zone: ZoneId, now: Instant): Interval? {
        val start = checkNotNull(day(from)).atStartOfDay(zone).toInstant()
        val end = minOf(checkNotNull(day(to)).plusDays(1).atStartOfDay(zone).toInstant(), now)
        return if (end > start) Interval(start, end) else null
    }

    /** The two ends as instants, for the request of a report. Null like [interval]. */
    fun exportRange(zone: ZoneId, now: Instant): HealthRecordExportRequest.Range? =
        interval(zone, now)?.let { HealthRecordExportRequest.Range(startDate = iso8601(it.start), endDate = iso8601(it.end)) }

    companion object {
        /** Null for what is no day, and for a window that ends before it starts. */
        fun of(from: String, to: String): ReportWindow? {
            val start = day(from) ?: return null
            val end = day(to) ?: return null
            return if (start <= end) ReportWindow(from, to) else null
        }

        fun of(preparation: EncounterPreparation): ReportWindow? = of(from = preparation.from, to = preparation.to)

        private val dayKey = Regex("\\d{4}-\\d{2}-\\d{2}")

        internal fun day(key: String): LocalDate? = if (dayKey.matches(key)) tryOrNull { LocalDate.parse(key) } else null
    }
}

// inlined: instant, formatter: `iso8601`
// inlined: dayComponents, dayNumber: `LocalDate`
