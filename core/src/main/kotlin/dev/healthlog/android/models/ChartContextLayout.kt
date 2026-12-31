package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Where the marks of a [ChartContext] stand on a drawn metric chart.
 *
 * Every mark is a calendar day of the record and stands on that day of the axis,
 * which runs in the zone of this device like the day values on it ([onDeviceDays]):
 * a medication change stands in the middle of its day, an illness or a phase
 * covers its days from the first midnight to the one after the last. What lies
 * outside the window is left out, what reaches past an edge is cut there, so
 * today's change still shows on a window that ends now.
 */
object ChartContextLayout {
    /** The longest window whose chart still shows days. A longer one has no cycle ribbon. */
    const val cycleMaximumDays = 90

    /** Null when no mark falls into [window]: the chart then draws as it did before. A chart of hours gets none. */
    fun resolve(
        context: ChartContext?,
        window: ClosedRange<Instant>,
        rangeDays: Int,
        showCycle: Boolean,
        timeZone: ZoneId = HLClock.zone(),
    ): ChartContextMarks? {
        if (context == null || rangeDays <= 1 || window.start >= window.endInclusive) return null
        val days = DayReader(window, timeZone)

        val lines = mutableListOf<ChartContextMarks.Line>()
        val anchors = mutableListOf<ChartContextMarks.Anchor>()
        for (mark in foldingStartDoses(context.medications)) {
            val day = days.span(from = mark.date, through = mark.date) ?: continue
            val at = day.start.addingTimeInterval(day.endInclusive.timeIntervalSince(day.start) / 2)
            lines += ChartContextMarks.Line(id = mark.id, at = at)
            anchors += ChartContextMarks.Anchor(at = at, entry = ChartContextMarks.Entry.Medication(mark))
        }
        val areas = mutableListOf<ChartContextMarks.Span>()
        for (span in context.illnesses) {
            val range = days.span(from = span.start, through = span.end ?: context.today) ?: continue
            areas += ChartContextMarks.Span(id = span.id, range = range)
            anchors += ChartContextMarks.Anchor(at = range.start, entry = ChartContextMarks.Entry.Illness(span))
        }
        for (notice in context.hypertensionNotices) {
            val day = days.span(from = notice.date, through = notice.date) ?: continue
            val at = day.start.addingTimeInterval(day.endInclusive.timeIntervalSince(day.start) / 2)
            lines += ChartContextMarks.Line(id = notice.id, at = at)
            anchors += ChartContextMarks.Anchor(at = at, entry = ChartContextMarks.Entry.HypertensionNotice(notice))
        }
        val phases = mutableListOf<ChartContextMarks.PhaseSpan>()
        var hasCycle = false
        if (rangeDays <= cycleMaximumDays) {
            for ((index, phase) in context.cyclePhases.withIndex()) {
                val range = days.span(from = phase.start, through = phase.end) ?: continue
                hasCycle = true
                if (showCycle) phases += ChartContextMarks.PhaseSpan(id = index, range = range, phase = phase.phase)
            }
        }
        if (anchors.isEmpty() && !hasCycle) return null
        return ChartContextMarks(
            window = window,
            lines = lines,
            areas = areas,
            phases = phases,
            // Stable: two marks on one day keep the server's order, medication first.
            anchors = anchors.sortedBy { it.at },
            hasCycle = hasCycle,
        )
    }

    /** A dose change on the day its medication starts becomes the dose of the start, one mark for that day. */
    fun foldingStartDoses(marks: List<ChartContextMedicationMark>): List<ChartContextMedicationMark> {
        fun day(mark: ChartContextMedicationMark): String = "${mark.medicationId}|${mark.date}"
        val startDays = marks.filter { it.kind == ChartContextMedicationMark.Kind.start }.map(::day).toSet()
        val changeDose = mutableMapOf<String, String>()
        for (mark in marks) {
            if (mark.kind != ChartContextMedicationMark.Kind.doseChange || day(mark) !in startDays) continue
            if (mark.dose != null) changeDose.putIfAbsent(day(mark), mark.dose)
        }
        return marks.mapNotNull { mark ->
            when {
                mark.kind == ChartContextMedicationMark.Kind.doseChange && day(mark) in startDays -> null
                mark.kind == ChartContextMedicationMark.Kind.start && mark.dose == null -> mark.copy(dose = changeDose[day(mark)])
                else -> mark
            }
        }
    }

    /** Reads day keys as days of the account, cut to the window. */
    private class DayReader(val window: ClosedRange<Instant>, val timeZone: ZoneId) {
        /** From the first midnight to the one after the last. Null when they miss the window or a key is no date. */
        fun span(from: String, through: String): ClosedRange<Instant>? {
            val start = ProfileDay.startOfDay(forKey = from, timeZone = timeZone) ?: return null
            val end = ProfileDay.startOfDay(forKey = ProfileDay.key(through, addingDays = 1), timeZone = timeZone) ?: return null
            if (start >= end || start >= window.endInclusive || end <= window.start) return null
            return maxOf(start, window.start)..minOf(end, window.endInclusive)
        }
    }
}

/** The marks of one chart, resolved. */
data class ChartContextMarks(
    val window: ClosedRange<Instant>,
    val lines: List<Line>,
    val areas: List<Span>,
    val phases: List<PhaseSpan>,
    /** In the order of time. */
    val anchors: List<Anchor>,
    /** Whether the window holds cycle phases at all: then the switch shows. */
    val hasCycle: Boolean,
) {
    /** One dashed line per medication mark or notification of the watch, in the middle of its day. */
    data class Line(val id: String, val at: Instant)

    /** One faint wash per illness. */
    data class Span(val id: String, val range: ClosedRange<Instant>)

    /** One phase on the ribbon along the floor of the plot. */
    data class PhaseSpan(val id: Int, val range: ClosedRange<Instant>, val phase: ChartContextCyclePhase.Phase)

    /** What a mark under the chart opens to. */
    sealed interface Entry {
        data class Medication(val mark: ChartContextMedicationMark) : Entry
        data class Illness(val span: ChartContextIllnessSpan) : Entry
        data class HypertensionNotice(val notice: ChartContextHypertensionNotice) : Entry

        val id: String
            get() = when (this) {
                is Medication -> "medication:${mark.id}"
                is Illness -> "illness:${span.id}"
                is HypertensionNotice -> "hypertension:${notice.id}"
            }

        val isIllness: Boolean
            get() = this is Illness

        val isHypertensionNotice: Boolean
            get() = this is HypertensionNotice
    }

    /** A mark a person can open. */
    data class Anchor(val at: Instant, val entry: Entry)

    /** The marks closer together than a fingertip share one place on the rail. */
    data class Group(
        /** Share of the window, 0 at its start, 1 at its end. */
        val position: Double,
        val entries: List<Entry>,
    ) {
        val id: String
            get() = entries.joinToString("|") { it.id }
    }

    /** Share of the window [of] stands at, 0 to 1. */
    fun position(of: Instant): Double {
        val span = window.endInclusive.timeIntervalSince(window.start)
        if (span <= 0) return 0.0
        return (of.timeIntervalSince(window.start) / span).coerceIn(0.0, 1.0)
    }

    /** The places on a plot [plotWidth] wide. A mark less than [minimumGap] behind the first of a group joins it. */
    fun groups(plotWidth: Double, minimumGap: Double): List<Group> {
        val gap = minimumGap / maxOf(plotWidth, 1.0)
        val groups = mutableListOf<Group>()
        for (anchor in anchors) {
            val position = position(of = anchor.at)
            val last = groups.lastOrNull()
            if (last != null && position - last.position < gap) {
                groups[groups.lastIndex] = last.copy(entries = last.entries + anchor.entry)
            } else {
                groups += Group(position, listOf(anchor.entry))
            }
        }
        return groups
    }
}

// MARK: - Wording and links

/** The words of a mark, and where its `href` leads in the app. */
object ChartContextWording {
    /** What happened, in the words of the record. */
    fun text(entry: ChartContextMarks.Entry, dayText: (String) -> String = ::dayText): String = when (entry) {
        is ChartContextMarks.Entry.Illness -> {
            val end = entry.span.end
            if (end == null) {
                localized("chartContext.illnessOpen %@", entry.span.label)
            } else {
                localized("chartContext.illness %@ %@", entry.span.label, dayText(end))
            }
        }
        is ChartContextMarks.Entry.Medication -> medicationText(entry.mark)
        is ChartContextMarks.Entry.HypertensionNotice -> localized("Hypertension notification")
    }

    private fun medicationText(mark: ChartContextMedicationMark): String {
        val name = mark.name
        val dose = mark.dose?.ifEmpty { null }?.let { MedicationDoseText.shown(it) }
        return when (mark.kind) {
            ChartContextMedicationMark.Kind.start -> when {
                mark.estimated -> localized("chartContext.startEstimated %@", name)
                dose != null -> localized("chartContext.startDose %@ %@", name, dose)
                else -> localized("chartContext.start %@", name)
            }
            ChartContextMedicationMark.Kind.doseChange ->
                if (dose != null) localized("chartContext.doseChange %@ %@", name, dose) else localized("chartContext.doseChangeBare %@", name)
            ChartContextMedicationMark.Kind.stop -> localized("chartContext.stop %@", name)
            ChartContextMedicationMark.Kind.pause -> localized("chartContext.pause %@", name)
            ChartContextMedicationMark.Kind.resume -> localized("chartContext.resume %@", name)
        }
    }

    /** The day a mark names: its own, of an illness the first one. */
    fun day(entry: ChartContextMarks.Entry): String = when (entry) {
        is ChartContextMarks.Entry.Medication -> entry.mark.date
        is ChartContextMarks.Entry.Illness -> entry.span.start
        is ChartContextMarks.Entry.HypertensionNotice -> entry.notice.date
    }

    /** The key as a date, read at its anchor in UTC, so no zone moves it. The key itself when it is none. */
    fun dayText(key: String): String {
        val anchor = ProfileDay.anchor(forKey = key) ?: return key
        return LocaleFormats.current.date(anchor, "dMMMy", AppLanguage.current.formattingLocale, ZoneOffset.UTC)
    }

    /** What is read aloud for one place on the rail: every mark there, the day first. */
    fun spoken(entries: List<ChartContextMarks.Entry>, dayText: (String) -> String = ::dayText): String =
        entries.joinToString("; ") { "${dayText(day(it))}, ${text(it, dayText)}" }

    /** The page behind the `href` of a mark: a medication or an illness. Null for anything else, which opens nothing. */
    fun link(`for`: ChartContextMarks.Entry): RelatedLink? {
        val (href, label) = when (`for`) {
            is ChartContextMarks.Entry.Medication -> `for`.mark.href to `for`.mark.name
            is ChartContextMarks.Entry.Illness -> `for`.span.href to `for`.span.label
            // The sentence beside it says all there is; no record behind it.
            is ChartContextMarks.Entry.HypertensionNotice -> return null
        }
        val (kind, id) = target(href) ?: return null
        return RelatedLink(kind = kind, recordID = id, label = label, date = day(`for`))
    }

    /** The kind and the id an `href` names, if the app has a page for it. */
    fun target(href: String): Pair<RelatedLink.Kind, String>? {
        if (!href.startsWith("/") || href.startsWith("//")) return null
        val parts = href.takeWhile { it != '?' && it != '#' }.splitOmittingEmpty('/')
        if (parts.size != 2 || !isRecordID(parts[1])) return null
        return when (parts[0]) {
            "medications" -> RelatedLink.Kind.medication to parts[1]
            "illness" -> RelatedLink.Kind.conditionEpisode to parts[1]
            else -> null
        }
    }

    /** As the server makes them: letters, digits, `-` and `_`. */
    private fun isRecordID(id: String): Boolean =
        id.length in 1..128 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }
}
