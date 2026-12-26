package dev.healthlog.android.screens.visits

import androidx.compose.foundation.lazy.items
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.EncounterSeriesRef
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitSide
import dev.healthlog.android.models.VisitSuggestions
import dev.healthlog.android.repositories.series
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The words of the visit list and the visit page, from the visit alone. */
object VisitsPresentation {
    const val symbol = "calendar.badge.clock"
    const val procedureSymbol = "bandage"

    /** The practice, else the doctor, else the kind: a row always has a title. */
    fun title(visit: Visit): String = trimmed(visit.practitioner?.practice) ?: trimmed(visit.practitioner?.name) ?: kindName(visit.kind)

    /** A status that changes what the row means comes first, then the time and the specialty. */
    fun detail(visit: Visit): String? = HLRowDetail.joined(listOf(rowStatus(visit), HLDateFormat.dateTime(visit.occurredAt), trimmed(visit.practitioner?.specialty)))

    /** Called off or missed. Planned and done go without saying under their headings. */
    fun rowStatus(visit: Visit): String? = if (visit.status == "CANCELLED" || visit.status == "NO_SHOW") statusName(visit.status) else null

    /** Null for one this app does not know. */
    fun statusName(status: String?): String? = when (status) {
        "PLANNED" -> localized("visit.status.planned")
        "DONE" -> localized("visit.status.done")
        "CANCELLED" -> localized("visit.status.cancelled")
        "NO_SHOW" -> localized("visit.status.noShow")
        else -> null
    }

    fun kindName(kind: String?): String = when (kind) {
        "ROUTINE" -> localized("visit.kind.routine")
        "ACUTE" -> localized("visit.kind.acute")
        "SPECIALIST" -> localized("visit.kind.specialist")
        "PREVENTIVE" -> localized("visit.kind.preventive")
        "EMERGENCY" -> localized("visit.kind.emergency")
        "HOSPITAL" -> localized("visit.kind.hospital")
        "THERAPY" -> localized("visit.kind.therapy")
        "PROCEDURE" -> localized("visit.kind.procedure")
        else -> localized("visit.kind.other")
    }

    fun sideName(side: VisitSide): String = when (side) {
        VisitSide.left -> localized("imaging.side.LEFT")
        VisitSide.right -> localized("imaging.side.RIGHT")
        VisitSide.both -> localized("imaging.side.BOTH")
    }

    /** Where on the body, with its side; null for neither. */
    fun bodySite(visit: Visit): String? = HLRowDetail.joined(listOf(trimmed(visit.bodySite), visit.laterality?.let(::sideName)))

    fun procedureTitle(visit: Visit): String = if (trimmed(visit.bodySite) == null) title(visit) else bodySite(visit) ?: title(visit)

    /** The day, and who it was with where the title is the site. */
    fun procedureDetail(visit: Visit): String? = HLRowDetail.joined(
        listOf(HLDateFormat.date(visit.occurredAt), if (trimmed(visit.bodySite) == null) null else trimmed(visit.practitioner?.practice) ?: trimmed(visit.practitioner?.name)),
    )

    /** What the server resolved, else (before 1.43) what the links of the visit name. */
    fun related(visit: Visit): List<RelatedLink> = visit.related?.items ?: visit.links?.rows.orEmpty()

    /** The times the server takes, from 1900 to ten years ahead. The visit's own stays possible. */
    fun pickerRange(keeping: Instant, now: Instant = HLClock.now(), zone: ZoneId = HLClock.zone()): ClosedRange<Instant> {
        val first = LocalDate.of(1900, 1, 2).atStartOfDay(zone).toInstant()
        val last = now.atZone(zone).plusYears(10).minusDays(3).toInstant()
        return minOf(first, keeping)..maxOf(last, keeping)
    }

    fun choice(candidate: VisitSuggestions.Candidate): String {
        val who = trimmed(candidate.practitionerName) ?: kindName(candidate.kind)
        return HLRowDetail.joined(listOf(who, HLDateFormat.date(candidate.occurredAt))) ?: who
    }

    /** Reason or outcome as written: every line break stays, only the space around it goes. */
    fun note(text: String?): String? = text?.replace("\r\n", "\n")?.replace("\r", "\n")?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    fun trimmed(text: String?): String? = text?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    fun seriesTitle(title: String?): String = trimmed(title) ?: localized("series.untitled")

    /** "Session 3 of 6"; null for one that was called off or missed. */
    fun seriesSession(series: EncounterSeriesRef): String? {
        val number = series.sessionNumber ?: return null
        return series.plannedSessions?.let { localized("series.sessionOf %lld %lld", number, it) } ?: localized("series.session %lld", number)
    }
}

// inlined: TreatmentSeriesWording: seriesTitle and seriesSession; the module of the settings has the rest of it
