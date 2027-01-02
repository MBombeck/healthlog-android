package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLDrillRow
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.MedicationDoseHistoryStatus
import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.isAutoRecordedTake
import dev.healthlog.android.screens.shared.ClockTimeText
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDoseLook
import dev.healthlog.android.widgetshared.MedicationDosePhase
import dev.healthlog.android.widgetshared.MedicationDoseTone
import java.time.Instant

/** What the full history shows. Forgotten when the page closes. */
internal enum class LedgerFilter { alle, nichtGenommen }

object LedgerHistorySection {
    enum class Mode {
        /** On the page of the medication: the newest, and a row to all. */
        preview,

        /** All, on a page of their own with the filter. */
        full,
    }

    const val previewCount = 5

    fun previewRows(rows: List<MedicationDoseHistoryRow>): List<MedicationDoseHistoryRow> = rows.sortedByDescending { it.at }.take(previewCount)

    /** Wherever there is a history at all. */
    fun showsFullListRow(rows: List<MedicationDoseHistoryRow>): Boolean = rows.isNotEmpty()

    /** Skipped and missed for "Not taken". What is still to come has not had its chance. */
    internal fun visibleRows(rows: List<MedicationDoseHistoryRow>, mode: Mode, filter: LedgerFilter): List<MedicationDoseHistoryRow> {
        if (mode == Mode.preview) return previewRows(rows)
        val sorted = rows.sortedByDescending { it.at }
        return when (filter) {
            LedgerFilter.alle -> sorted
            LedgerFilter.nichtGenommen -> sorted.filter { it.status == MedicationDoseHistoryStatus.missed || it.status == MedicationDoseHistoryStatus.skipped }
        }
    }
}

/** What the rows of the ledger can do. */
class LedgerActions(
    val onMarkTaken: (MedicationDoseHistoryRow) -> Unit,
    val onMarkSkipped: (MedicationDoseHistoryRow) -> Unit,
    val onDelete: (MedicationDoseHistoryRow) -> Unit,
    /** Counts a dose taken off the plan for the slot nearest to it. */
    val onPin: (MedicationDoseHistoryRow) -> Unit,
    val onUnpin: (MedicationDoseHistoryRow) -> Unit,
)

/**
 * The history as the server graded it: every planned dose with what became of
 * it, and what was taken off the plan. It is what the adherence is counted
 * from, so the two never contradict each other, also after a change of the plan.
 */
@Composable
fun LedgerHistorySection(
    /** Asked again whenever it is drawn, so the pushed page follows the store too. */
    rows: () -> List<MedicationDoseHistoryRow>,
    /** Where a dose was injected: the ledger does not say, the pages of intakes do. */
    siteFor: (String) -> String?,
    actions: LedgerActions,
    now: Instant = HLClock.now(),
) {
    val path = LocalNavigationPath.current
    LedgerRows(rows(), LedgerHistorySection.Mode.preview, LedgerFilter.alle, now, siteFor, actions) {
        path?.add(PushedPage { FullPage(rows, siteFor, actions) })
    }
}

@Composable
private fun LedgerRows(
    rows: List<MedicationDoseHistoryRow>,
    mode: LedgerHistorySection.Mode,
    filter: LedgerFilter,
    now: Instant,
    siteFor: (String) -> String?,
    actions: LedgerActions,
    onShowAll: () -> Unit,
) {
    val shown = LedgerHistorySection.visibleRows(rows, mode, filter)
    HLSectionHeader(localizedString("History"), rank = HLSectionRank.area)
    if (shown.isEmpty()) {
        HLCard { HLEmptyNote(historyEmptyLabel(filter)) }
        return
    }
    HLCard(layout = HLCardLayout.rows) {
        for (row in shown) key(row.id) { LedgerHistoryRow(row, actions, now, site = row.intake?.id?.let(siteFor)) }
        if (mode == LedgerHistorySection.Mode.preview && LedgerHistorySection.showsFullListRow(rows)) {
            HlRowLink(onShowAll, Modifier.testTag("med.history.showAll")) { HLDrillRow(localizedString("med.history.show_all"), count = rows.size) }
        }
    }
}

@Composable
private fun FullPage(rows: () -> List<MedicationDoseHistoryRow>, siteFor: (String) -> String?, actions: LedgerActions) {
    var filter by rememberSaveable { mutableStateOf(LedgerFilter.alle) }
    HistoryPage(filter, { filter = it }) {
        LedgerRows(rows(), LedgerHistorySection.Mode.full, filter, HLClock.now(), siteFor, actions, onShowAll = {})
    }
}

/** The page with the whole history: its title, and the filter in the bar. */
@Composable
internal fun HistoryPage(filter: LedgerFilter, onFilter: (LedgerFilter) -> Unit, content: @Composable () -> Unit) {
    val path = LocalNavigationPath.current
    val all = localizedString("All")
    val notTaken = localizedString("Not taken")
    HLNavigationPage(
        onBack = { path?.pop() },
        title = localizedString("History"),
        actions = HLTabHeaderActions(
            HLTabHeaderAction.filter(localizedString("Filter history"), isSelected = filter != LedgerFilter.alle) {
                Button(all, isSelected = filter == LedgerFilter.alle) { onFilter(LedgerFilter.alle) }
                Button(notTaken, isSelected = filter == LedgerFilter.nichtGenommen) { onFilter(LedgerFilter.nichtGenommen) }
            },
        ),
    ) { HlDeleteConfirmation { HLPage { content() } } }
}

@Composable
internal fun historyEmptyLabel(filter: LedgerFilter): String = when (filter) {
    LedgerFilter.alle -> localizedString("No intakes logged yet.")
    LedgerFilter.nichtGenommen -> localizedString("No missed intakes in your history.")
}

object LedgerHistoryRow {
    /**
     * What was logged for a dose taken, and nothing where the log is silent: then it was the dose of the plan of that
     * day, and the server keeps no trace of a change that touches the amount alone. The one of today may be wrong.
     */
    fun shownDose(row: MedicationDoseHistoryRow): String? = when (row.status) {
        MedicationDoseHistoryStatus.takenOnTime, MedicationDoseHistoryStatus.takenLate, MedicationDoseHistoryStatus.adHoc ->
            row.intake?.doseTaken?.trim()?.ifEmpty { null }?.let { MedicationDoseText.shown(it) }
        else -> null
    }

    /** Only what asks for a look carries a colour: late and missed. */
    fun statusLine(status: MedicationDoseHistoryStatus?): HLRowStatus? = when (status) {
        MedicationDoseHistoryStatus.takenOnTime -> HLRowStatus(MedicationDosePhase.taken.title)
        MedicationDoseHistoryStatus.adHoc -> HLRowStatus(localized("med.ledger.status.adhoc"))
        MedicationDoseHistoryStatus.takenLate -> HLRowStatus(MedicationDosePhase.takenLate.title, tone = HLBadge.Tone.warning)
        MedicationDoseHistoryStatus.skipped -> HLRowStatus(MedicationDosePhase.skipped.title)
        MedicationDoseHistoryStatus.missed -> HLRowStatus(MedicationDosePhase.missed.title, tone = HLBadge.Tone.critical)
        MedicationDoseHistoryStatus.upcoming -> HLRowStatus(MedicationDosePhase.pending.title)
        null -> null
    }

    /** The state the server resolved, so an open dose of today says "Due" or "Overdue"; without it the older word. */
    fun statusLine(row: MedicationDoseHistoryRow): HLRowStatus? {
        val phase = if (row.isAdHoc) null else MedicationDosePhase.of(row.stateRaw, takenLate = row.takenLate == true)
        val look = MedicationDoseLook(phase ?: return statusLine(row.status))
        return when (look.tone) {
            MedicationDoseTone.warning, MedicationDoseTone.late -> HLRowStatus(look.title, tone = HLBadge.Tone.warning)
            MedicationDoseTone.critical -> HLRowStatus(look.title, tone = HLBadge.Tone.critical)
            MedicationDoseTone.quiet, MedicationDoseTone.due, MedicationDoseTone.success, MedicationDoseTone.muted -> HLRowStatus(look.title)
        }
    }

    /** What the long press offers for a row. */
    data class Offers(val marksTaken: Boolean, val marksSkipped: Boolean, val pins: Boolean, val unpins: Boolean, val deletes: Boolean) {
        val any: Boolean get() = marksTaken || marksSkipped || pins || unpins || deletes
    }

    /** A dose to come is never marked, and a planned one without a row has nothing to write to. */
    fun offers(row: MedicationDoseHistoryRow, now: Instant): Offers {
        // The server has nothing to correct yet. Taken back it is never sent.
        if (row.waits) return Offers(marksTaken = false, marksSkipped = false, pins = false, unpins = false, deletes = true)
        val hasIntake = row.intake?.id != null
        val canRetroMark = hasIntake && row.at <= now && row.status != MedicationDoseHistoryStatus.upcoming
        val currentlyTaken = row.status == MedicationDoseHistoryStatus.takenOnTime || row.status == MedicationDoseHistoryStatus.takenLate ||
            row.status == MedicationDoseHistoryStatus.adHoc
        return Offers(
            marksTaken = canRetroMark && !currentlyTaken,
            marksSkipped = canRetroMark && row.status != MedicationDoseHistoryStatus.skipped,
            pins = row.isAdHoc && hasIntake && row.nearestSlot?.filled == false,
            unpins = !row.isAdHoc && row.pinned == true && hasIntake,
            deletes = hasIntake,
        )
    }

    /** Beside the time: for which dose a late one counts, and which slot one off the plan could have served. */
    fun contextCaption(row: MedicationDoseHistoryRow): String? {
        if (row.intake?.isAutoRecordedTake == true) return localized("med.history.auto_recorded")
        if (row.status == MedicationDoseHistoryStatus.takenLate) {
            return localized("med.ledger.for_dose", row.timeOfDay?.let { ClockTimeText.wire(it) } ?: HLTimeFormat.time(row.at, UserDefaults.standard))
        }
        val slot = row.nearestSlot
        return if (row.isAdHoc && slot != null) localized("med.ledger.due_context", ClockTimeText.wire(slot.timeOfDay)) else null
    }
}

/** One entry: when, the facts beside it on one line, the dose, and the server's word under it. */
@Composable
fun LedgerHistoryRow(row: MedicationDoseHistoryRow, actions: LedgerActions, now: Instant = HLClock.now(), site: String? = null) {
    val date = row.intake?.takenAt ?: row.at
    val timestamp = "${HLDateFormat.dayMonth(date)}, ${HLTimeFormat.time(date, UserDefaults.standard)}"
    val detail = HLRowDetail.text(
        LedgerHistoryRow.contextCaption(row),
        site?.let(IntakeHistoryRow::injectionSiteLabel),
        row.provenance?.let { localizedString(it.labelResource) },
        if (row.pinned == true && !row.isAdHoc) localizedString("med.ledger.pinned_badge") else null,
    )
    val status = LedgerHistoryRow.statusLine(row)
    val offers = LedgerHistoryRow.offers(row, now)
    val taken = localizedString("Mark as taken")
    val skipped = localizedString("Mark as skipped")
    val pin = localizedString("med.ledger.action.pin")
    val unpin = localizedString("med.ledger.action.unpin")
    val delete = rememberDeleteMenuEntry(HLDeleteAction.undoable { actions.onDelete(row) })
    ContextMenu(
        {
            if (offers.marksTaken) Button(taken, "checkmark.circle") { actions.onMarkTaken(row) }
            if (offers.marksSkipped) Button(skipped, "forward.end") { actions.onMarkSkipped(row) }
            // omitted: accessibilityHint: the row beside it already names the slot
            if (offers.pins) Button(pin, "pin") { actions.onPin(row) }
            if (offers.unpins) Button(unpin, "pin.slash") { actions.onUnpin(row) }
            if (offers.deletes) {
                Divider()
                HLDeleteMenuItem(delete)
            }
        },
        isEnabled = offers.any,
    ) {
        val dose = LedgerHistoryRow.shownDose(row)
        if (dose != null) HLHistoryRow(timestamp, dose, detail = detail, status = status) else HLRow(timestamp, detail = detail, status = status)
    }
}

// omitted: scheduledDose: the plan of today says nothing about that day, see shownDose
