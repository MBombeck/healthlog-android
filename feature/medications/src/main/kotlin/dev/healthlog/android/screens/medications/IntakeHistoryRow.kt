package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.isAutoRecordedTake
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant

object IntakeHistoryRow {
    /** Seconds after which an open dose reads as skipped. */
    const val autoSkipGrace = 24 * 60 * 60L

    /** What was logged for a dose taken, see [LedgerHistoryRow.shownDose]. A skipped, planned or open one took nothing. */
    fun shownDose(event: PaginatedIntakeEvent): String? =
        if (event.takenAt == null || event.skipped) null else event.doseTaken?.trim()?.ifEmpty { null }?.let { MedicationDoseText.shown(it) }

    /** A site this app cannot name reads "unknown site", never the raw code. */
    fun injectionSiteLabel(raw: String): String = (InjectionSite.parse(raw) ?: InjectionSite.unknown).localizedLabel
}

/**
 * One intake of the history of a server without a ledger. A long press marks,
 * corrects the time or deletes. A dose to come can only be deleted.
 */
@Composable
fun IntakeHistoryRow(
    event: PaginatedIntakeEvent,
    canRetroMark: Boolean,
    onMarkTaken: () -> Unit,
    onMarkSkipped: () -> Unit,
    onDelete: () -> Unit,
    now: Instant = HLClock.now(),
    onEditTime: (() -> Unit)? = null,
) {
    val date = event.takenAt ?: event.scheduledFor
    val timestamp = "${HLDateFormat.dayMonth(date)}, ${HLTimeFormat.time(date, UserDefaults.standard)}"
    val detail = HLRowDetail.text(
        if (event.isAutoRecordedTake) localizedString("med.history.auto_recorded") else null,
        event.injectionSite?.let(IntakeHistoryRow::injectionSiteLabel),
    )
    // An open one long past its time reads as skipped; the server gets there later.
    val phase = when {
        event.skipped || event.isEffectivelySkipped(now) -> MedicationDosePhase.skipped
        event.takenAt != null -> MedicationDosePhase.taken
        event.scheduledFor > now -> MedicationDosePhase.pending
        else -> MedicationDosePhase.due
    }
    val isTaken = event.takenAt != null && !event.skipped
    val editTime = localizedString("med.history.edit_time.action")
    val taken = localizedString("Mark as taken")
    val skipped = localizedString("Mark as skipped")
    val delete = rememberDeleteMenuEntry(HLDeleteAction.undoable { onDelete() })
    ContextMenu({
        // Only a dose that was taken has a time to correct.
        if (onEditTime != null && isTaken) Button(editTime, "clock.arrow.circlepath", action = onEditTime)
        if (canRetroMark) {
            if (!isTaken) Button(taken, "checkmark.circle", action = onMarkTaken)
            if (!event.skipped) Button(skipped, "xmark.circle", action = onMarkSkipped)
            Divider()
        }
        HLDeleteMenuItem(delete)
    }) {
        val shown = IntakeHistoryRow.shownDose(event)
        val status = HLRowStatus(phase.title)
        if (shown != null) HLHistoryRow(timestamp, shown, detail = detail, status = status) else HLRow(timestamp, detail = detail, status = status)
    }
}

// MARK: - Auto-skip grace

/** Still open, and its time is more than a day ago. Only how it looks; nothing is written. */
fun PaginatedIntakeEvent.isEffectivelySkipped(now: Instant = HLClock.now()): Boolean =
    !skipped && takenAt == null && scheduledFor.plusSeconds(IntakeHistoryRow.autoSkipGrace) < now
