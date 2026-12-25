package dev.healthlog.android.screens.notifications

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementReminderEvent
import dev.healthlog.android.models.MeasurementReminderEventKind
import dev.healthlog.android.models.MeasurementReminderEventSource
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.primaryValue
import dev.healthlog.android.screens.dashboard.tiles.VorsorgeNextDue
import dev.healthlog.android.screens.shared.HistoryLineChart
import dev.healthlog.android.stores.MeasurementReminderLedger
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.temporal.ChronoUnit

/** What a card of a check-up says and does. When something is due comes from the server; here it is only put into words. */
object VorsorgeCard {
    sealed interface DueBucket {
        data object None : DueBucket
        data class Overdue(val days: Int) : DueBucket
        data object Today : DueBucket
        data object Tomorrow : DueBucket
        data class InDays(val days: Int) : DueBucket

        val isDue: Boolean
            get() = this is Today || this is Overdue
    }

    /** By the days of the account, not of the phone. */
    fun dueBucket(nextDueAt: Instant?, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): DueBucket {
        val due = nextDueAt ?: return DueBucket.None
        val days = ChronoUnit.DAYS.between(calendar.day(now), calendar.day(due)).toInt()
        return when {
            days < 0 -> DueBucket.Overdue(-days)
            days == 0 -> DueBucket.Today
            days == 1 -> DueBucket.Tomorrow
            else -> DueBucket.InDays(days)
        }
    }

    /** The coach stores a key of the catalogue as the name, a person their own words. */
    fun resolvedLabel(`for`: MeasurementReminderRow): String? {
        val trimmed = `for`.label.trimmingWhitespacesAndNewlines().ifEmpty { return null }
        return if (`for`.origin == MeasurementReminderRow.Origin.coach) localized(trimmed) else trimmed
    }

    fun title(`for`: MeasurementReminderRow): String =
        resolvedLabel(`for`) ?: MeasurementReminderType.label(`for`.measurementType, fallback = "")

    sealed interface PrimaryAction {
        data class Measure(val kind: MetricKind) : PrimaryAction
        data object CheckIn : PrimaryAction
        data object MarkDone : PrimaryAction
    }

    fun primaryAction(`for`: MeasurementReminderRow): PrimaryAction {
        if (MeasurementReminderType.isMentalHealthScreening(`for`.measurementType)) return PrimaryAction.CheckIn
        return VorsorgeNextDue.prefillKind(forServerType = `for`.measurementType)?.let { PrimaryAction.Measure(it) } ?: PrimaryAction.MarkDone
    }

    sealed interface DetailArm {
        data class Metric(val kind: MetricKind) : DetailArm
        data class Screening(val instrument: MentalHealthInstrument) : DetailArm
        data object FreeText : DetailArm
    }

    fun detailArm(`for`: MeasurementReminderRow): DetailArm {
        val type = `for`.measurementType
        mentalHealthInstrument(forServerType = type)?.let { return DetailArm.Screening(it) }
        // Ketones have a history to show, but no form that takes one.
        val kind = VorsorgeNextDue.prefillKind(forServerType = type) ?: MetricKind.bloodKetones.takeIf { type == "BLOOD_KETONES" }
        return kind?.let { DetailArm.Metric(it) } ?: DetailArm.FreeText
    }

    fun mentalHealthInstrument(forServerType: String?): MentalHealthInstrument? = when (forServerType) {
        "PHQ9_SCORE" -> MentalHealthInstrument.phq9
        "GAD7_SCORE" -> MentalHealthInstrument.gad7
        "WHO5_SCORE" -> MentalHealthInstrument.who5
        "SCI_SCORE" -> MentalHealthInstrument.sci
        else -> null
    }

    /** The oldest first. One value is no line. */
    fun chartPoints(from: List<Measurement>): List<HistoryLineChart.Point>? =
        if (from.size < 2) null else from.reversed().map { HistoryLineChart.Point(it.id, it.recordedAt, it.primaryValue) }

    /** Between a fifth and the whole height, so that the lowest bar is still seen. */
    fun stripHeights(values: List<Double>): List<Double>? {
        if (values.size < 2) return null
        val min = values.min()
        val span = (values.max() - min).takeIf { it != 0.0 } ?: 1.0
        return values.map { 0.18 + (it - min) / span * 0.82 }
    }

    fun shouldShowEmptyState(reminders: List<MeasurementReminderRow>): Boolean = reminders.isEmpty()

    /** The sources explain the check-ups, and there are none on an empty page. */
    fun showsSources(reminders: List<MeasurementReminderRow>): Boolean = !shouldShowEmptyState(reminders)

    fun dueDisplayText(nextDueAt: Instant?, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): String =
        when (val bucket = dueBucket(nextDueAt, now, calendar)) {
            DueBucket.None -> localized("vorsorge.card.due.none")
            is DueBucket.Overdue -> if (bucket.days == 1) localized("vorsorge.card.due.overdueYesterday") else localized("vorsorge.card.due.overdue", bucket.days)
            DueBucket.Today -> localized("vorsorge.card.due.today")
            DueBucket.Tomorrow -> localized("vorsorge.card.due.tomorrow")
            is DueBucket.InDays -> localized("vorsorge.card.due.inDays", bucket.days)
        }

    fun lastDoneDisplayText(lastSatisfiedAt: Instant?, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): String {
        val last = lastSatisfiedAt ?: return "\u2014"
        return when (calendar.day(last)) {
            calendar.day(now) -> localized("medications.today")
            calendar.day(now).minusDays(1) -> localized("medications.yesterday")
            else -> HLDateFormat.date(last)
        }
    }

    /** "Every 30 days". A rule is only called one's own. */
    fun cadenceText(`for`: MeasurementReminderRow): String? {
        val days = `for`.intervalDays
        return when {
            days != null -> localized("vorsorge.card.cadence.everyNDays", days)
            `for`.isRRuleScheduled -> localized("vorsorge.card.cadence.custom")
            else -> null
        }
    }

    // MARK: - Skipping, putting off and the history

    fun isSnoozed(row: MeasurementReminderRow, now: Instant = HLClock.now()): Boolean = row.snoozedUntil?.let { it > now } == true

    /** Skipped after it was last done. */
    fun hasSkippedCurrentCycle(row: MeasurementReminderRow): Boolean {
        val skipped = row.lastSkippedAt ?: return false
        return row.lastSatisfiedAt?.let { skipped > it } ?: true
    }

    data class LedgerEntry(
        val id: String,
        val occurredAt: Instant,
        val kindKey: String,
        val sourceKey: String,
        val punctualityKey: String,
        /** A word of a newer server, shown as it came. */
        val unknownWireValue: String?,
    )

    sealed interface LedgerState {
        data object Loading : LedgerState
        data object Unsupported : LedgerState
        data object Empty : LedgerState
        data class Loaded(val entries: List<LedgerEntry>, val hasMore: Boolean) : LedgerState
        data class Failed(val entries: List<LedgerEntry>, val hasMore: Boolean) : LedgerState
    }

    fun ledgerState(ledger: MeasurementReminderLedger): LedgerState {
        val entries = ledger.events.map { ledgerEntry(it) }
        return when {
            ledger.isUnsupported -> LedgerState.Unsupported
            ledger.error != null -> LedgerState.Failed(entries, ledger.hasMore)
            !ledger.isLoaded -> LedgerState.Loading
            entries.isEmpty() -> LedgerState.Empty
            else -> LedgerState.Loaded(entries, ledger.hasMore)
        }
    }

    fun ledgerEntry(`for`: MeasurementReminderEvent) = LedgerEntry(
        id = `for`.id,
        occurredAt = `for`.occurredAt,
        kindKey = kindKey(`for`.kind),
        sourceKey = sourceKey(`for`.source),
        punctualityKey = if (`for`.onTime) "vorsorge.history.onTime" else "vorsorge.history.late",
        unknownWireValue = (`for`.kind as? MeasurementReminderEventKind.Unknown)?.wireValue ?: (`for`.source as? MeasurementReminderEventSource.Unknown)?.wireValue,
    )

    fun kindKey(kind: MeasurementReminderEventKind): String = when (kind) {
        MeasurementReminderEventKind.Satisfied -> "vorsorge.history.kind.satisfied"
        MeasurementReminderEventKind.Skipped -> "vorsorge.history.kind.skipped"
        is MeasurementReminderEventKind.Unknown -> "vorsorge.history.kind.unknown"
    }

    fun sourceKey(source: MeasurementReminderEventSource): String = when (source) {
        MeasurementReminderEventSource.Known.manual -> "vorsorge.history.source.manual"
        MeasurementReminderEventSource.Known.autoMeasurement -> "vorsorge.history.source.autoMeasurement"
        MeasurementReminderEventSource.Known.autoLab -> "vorsorge.history.source.autoLab"
        MeasurementReminderEventSource.Known.telegram -> "vorsorge.history.source.telegram"
        MeasurementReminderEventSource.Known.vaccination -> "vorsorge.history.source.vaccination"
        MeasurementReminderEventSource.Known.encounter -> "vorsorge.history.source.encounter"
        MeasurementReminderEventSource.Known.skip -> "vorsorge.history.source.skip"
        is MeasurementReminderEventSource.Unknown -> "vorsorge.history.source.unknown"
    }
}

// inlined: localizedKey, dayArgument: dueDisplayText
// inlined: ChartPoint: HistoryLineChart.Point
// inlined: displayOnlyKind: detailArm
// inlined: cadenceKeyAndArg: cadenceText
// inlined: unknownWireValue: ledgerEntry
// inlined: value: HistoryLineChart.Point
