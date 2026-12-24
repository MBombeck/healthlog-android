package dev.healthlog.android.stores

import dev.healthlog.android.models.ComplianceNotApplicableReason
import dev.healthlog.android.models.MedicationCompliancePayload
import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.models.MedicationDoseHistoryStatus
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.stores.MedicationDetailStore.ComplianceKPIState
import dev.healthlog.android.stores.MedicationDetailStore.ServerAdherence
import dev.healthlog.android.stores.MedicationDetailStore.VerlaufGlyph
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.math.abs

/** The long window of the plan, from an older server the 30 days. */
fun MedicationDetailStore.Companion.adherence(from: MedicationCompliancePayload): ServerAdherence =
    from.complianceDisplay?.let { ServerAdherence(it) } ?: ServerAdherence(from.compliance30)

fun MedicationDetailStore.complianceKPIState(): ComplianceKPIState {
    // Whatever the payload holds: it may be from before the switch.
    if (!medication.tracksIntake) return ComplianceKPIState.NotTracked
    val payload = compliance
        ?: return if (hasSettledComplianceLoad) ComplianceKPIState.Unavailable else ComplianceKPIState.Pending
    return when {
        payload.isApplicable -> ComplianceKPIState.Server(MedicationDetailStore.adherence(from = payload))
        payload.notApplicableReason == ComplianceNotApplicableReason.intakeNotTracked -> ComplianceKPIState.NotTracked
        else -> ComplianceKPIState.NotApplicable
    }
}

/** One circle per day, the oldest first. */
fun MedicationDetailStore.verlaufGlyphs(
    days: Int = 14,
    now: Instant = HLClock.now(),
    calendar: Calendar = profileCalendar,
): List<VerlaufGlyph> {
    doseHistory?.let { return ledgerGlyphs(it, days, now, calendar) }
    // Without the ledger of the server: from the doses, and from the plan where there are none.
    val today = calendar.startOfDay(now)
    val payload = compliance?.takeIf { it.isV170Capable }
    return (days - 1 downTo 0).map { offset ->
        val dayStart = calendar.dateByAddingDays(-offset, to = today)
        val dayEnd = calendar.dateByAddingDays(1, to = dayStart)
        if (dayStart > now) return@map VerlaufGlyph.noSchedule
        val dayEvents = intakes.filter { it.scheduledFor >= dayStart && it.scheduledFor < dayEnd }
        if (dayEvents.isNotEmpty()) return@map glyph(dayEvents, now)
        when (payload?.dailyCompliance?.get(calendar.day(dayStart).toString())?.wasDue) {
            true -> VerlaufGlyph.missed
            false -> VerlaufGlyph.noSchedule
            // iOS asks the plan here and gets the same circle either way: a day without a dose.
            null -> VerlaufGlyph.noSchedule
        }
    }
}

private fun ledgerGlyphs(ledger: MedicationDoseHistoryEnvelope, days: Int, now: Instant, calendar: Calendar): List<VerlaufGlyph> {
    val today = calendar.startOfDay(now)
    val rowsByDay = ledger.rows.groupBy { calendar.startOfDay(it.at) }
    return (days - 1 downTo 0).map { offset ->
        val dayStart = calendar.dateByAddingDays(-offset, to = today)
        val statuses = rowsByDay[dayStart]?.map { it.status }.orEmpty()
        when {
            dayStart > now || statuses.isEmpty() -> VerlaufGlyph.noSchedule
            MedicationDoseHistoryStatus.missed in statuses -> VerlaufGlyph.missed
            MedicationDoseHistoryStatus.takenLate in statuses -> VerlaufGlyph.late
            // Also a day whose doses are still ahead.
            else -> VerlaufGlyph.onTime
        }
    }
}

private fun glyph(forDay: List<PaginatedIntakeEvent>, now: Instant): VerlaufGlyph {
    val pastDue = forDay.filter { it.scheduledFor <= now }
    if (pastDue.isEmpty()) return VerlaufGlyph.onTime
    val taken = pastDue.filter { !it.skipped && it.takenAt != null }
    if (pastDue.size - taken.size - pastDue.count { it.skipped } > 0) return VerlaufGlyph.missed
    val allInTime = taken.all { event -> event.takenAt?.let { abs(it.timeIntervalSince(event.scheduledFor)) <= 30 * 60 } == true }
    return if (allInTime) VerlaufGlyph.onTime else VerlaufGlyph.late
}

// omitted: parseHeadlineDose: with the drug level in `MedicationDetailStore+PK.kt`
