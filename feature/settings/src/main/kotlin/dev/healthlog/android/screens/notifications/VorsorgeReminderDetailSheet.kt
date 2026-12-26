package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.screens.shared.HistoryLineChart
import dev.healthlog.android.stores.MeasurementRemindersStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

object VorsorgeReminderDetailSheet {
    val size: HLSheetSize = HLSheetSize.Standard
    const val showsCloseButton = false
}

/** One check-up: when, what to do, and what came of it so far. */
@Composable
fun VorsorgeReminderDetailSheet(
    row: MeasurementReminderRow,
    store: MeasurementRemindersStore,
    units: UnitPreferences,
    makeModel: () -> VorsorgeDetailModel,
    onMeasure: (MetricKind) -> Unit,
    onCheckIn: () -> Unit,
    onMarkDone: () -> Unit,
) {
    val model = remember(row.id) { makeModel() }
    // What the sheet itself does changes the row under it.
    val current = store.reminders.firstOrNull { it.id == row.id } ?: row
    LaunchedEffect(row.id) { model.load() }
    LaunchedEffect(row.id) { store.loadHistory(row.id, reset = true) }
    HLSheetScaffold(
        VorsorgeCard.title(row), size = VorsorgeReminderDetailSheet.size, action = HLSheetAction.done(), showsCloseButton = VorsorgeReminderDetailSheet.showsCloseButton,
    ) {
        HLPage {
            NextLastBlock(current)
            PrimaryButton(row, onMeasure, onCheckIn, onMarkDone)
            VorsorgeReminderLedgerActions(current, store)
            DetailBody(model, units, onCheckIn)
            VorsorgeReminderLedgerSection(current, store)
        }
    }
}

@Composable
private fun NextLastBlock(row: MeasurementReminderRow) = HLFactGroup {
    HLFactRow(localizedString("vorsorge.card.nextDue"), VorsorgeCard.dueDisplayText(row.nextDueAt))
    HLFactRow(localizedString("vorsorge.card.lastDone"), VorsorgeCard.lastDoneDisplayText(row.lastSatisfiedAt))
    row.snoozedUntil?.takeIf { VorsorgeCard.isSnoozed(row) }?.let { HLFactRow(localizedString("vorsorge.card.snoozed"), HLDateFormat.date(it)) }
    if (row.skipCount > 0) HLFactRow(localizedString("vorsorge.card.skipped"), localizedString("vorsorge.card.skipCount", row.skipCount))
}

@Composable
private fun PrimaryButton(row: MeasurementReminderRow, onMeasure: (MetricKind) -> Unit, onCheckIn: () -> Unit, onMarkDone: () -> Unit) {
    val dismiss = LocalDismiss.current
    when (val action = VorsorgeCard.primaryAction(row)) {
        is VorsorgeCard.PrimaryAction.Measure ->
            HLButton(localizedString("vorsorge.card.measureNow"), Modifier.testTag("vorsorge.detail.measureNow"), "plus", HLButton.Variant.secondary) {
                dismiss()
                onMeasure(action.kind)
            }
        VorsorgeCard.PrimaryAction.CheckIn ->
            HLButton(localizedString("vorsorge.card.checkIn"), Modifier.testTag("vorsorge.detail.checkIn"), "brain.head.profile", HLButton.Variant.secondary) {
                dismiss()
                onCheckIn()
            }
        VorsorgeCard.PrimaryAction.MarkDone ->
            HLButton(localizedString("vorsorge.card.markDone"), Modifier.testTag("vorsorge.detail.markDone"), "checkmark", HLButton.Variant.secondary) {
                onMarkDone()
                dismiss()
            }
    }
}

@Composable
private fun DetailBody(model: VorsorgeDetailModel, units: UnitPreferences, onCheckIn: () -> Unit) {
    when (val arm = model.arm) {
        VorsorgeCard.DetailArm.FreeText ->
            model.row.location?.ifEmpty { null }?.let { HLFactGroup { HLFactRow(localizedString("reminders.create.location.label"), it) } }
        is VorsorgeCard.DetailArm.Metric -> {
            if (model.isLoading && model.points.isEmpty()) {
                val spoken = localizedString("vorsorge.detail.history")
                Box(Modifier.fillMaxWidth().heightIn(min = 180.dp), Alignment.Center) { ProgressView(Modifier.semantics { contentDescription = spoken }) }
            } else {
                if (model.points.isNotEmpty()) HistoryChart(model, units)
                RecentReadings(model, units)
            }
        }
        is VorsorgeCard.DetailArm.Screening -> {
            val sheet = LocalHlSheetStack.current
            val dismiss = LocalDismiss.current
            if (model.points.isNotEmpty()) {
                val title = localizedString("vorsorge.detail.history")
                HLCard(layout = HLCardLayout.rows) {
                    HLRowButton({ sheet?.push(title) { HLPage { HistoryChart(model, units) } } }, Modifier.testTag("vorsorge.detail.screening.history")) {
                        HLRow(title, accessory = HLRowAccessory.Chevron)
                    }
                }
            }
            HLRowButton(
                {
                    dismiss()
                    onCheckIn()
                },
                Modifier.testTag("vorsorge.detail.screening.reference"),
            ) { HLRow(localizedString("vorsorge.detail.screening.reference")) }
        }
    }
}

@Composable
private fun HistoryChart(model: VorsorgeDetailModel, units: UnitPreferences) {
    val arm = model.arm
    val canonical = model.points.associateBy { it.id }
    val bands = (arm as? VorsorgeCard.DetailArm.Screening)
        ?.let { screening -> model.screeningRows.associate { it.id to localized("mentalHealth.band.${screening.instrument.rawValue}.${it.severityBand}") } }.orEmpty()
    fun text(point: HistoryLineChart.Point): String {
        val value = (canonical[point.id] ?: point).value
        val band = bands[point.id].orEmpty()
        return when {
            arm is VorsorgeCard.DetailArm.Metric -> MetricValueFormatter.formatScalar(value, kind = arm.kind, units = units)
            band.isNotEmpty() -> "${value.toInt()} ($band)"
            else -> "${value.toInt()}"
        }
    }
    HistoryLineChart(
        title = localizedString("vorsorge.detail.history"),
        points = if (arm is VorsorgeCard.DetailArm.Metric) model.points.map { it.copy(value = units.displayValue(it.value, arm.kind)) } else model.points,
        yDomain = model.yDomain,
        xValueLabel = localizedString("vorsorge.detail.axis.date"),
        yValueLabel = localizedString("vorsorge.detail.axis.value"),
        annotation = ::text,
        accessibilityDescription = { "${HLDateFormat.date(it.date)}: ${text(it)}" },
    )
}

@Composable
private fun RecentReadings(model: VorsorgeDetailModel, units: UnitPreferences) {
    if (model.metricMeasurements.isEmpty()) return
    HLCard(localizedString("vorsorge.detail.recent"), layout = HLCardLayout.rows) {
        for (measurement in model.metricMeasurements.take(7)) {
            key(measurement.id) { HLHistoryRow(HLDateFormat.date(measurement.recordedAt), MetricValueFormatter.formattedValue(measurement, units)) }
        }
    }
}

/** What was done, skipped or late, as the server keeps it. An older one has none, and then nothing is shown. */
@Composable
private fun VorsorgeReminderLedgerSection(row: MeasurementReminderRow, store: MeasurementRemindersStore) {
    val state = VorsorgeCard.ledgerState(store.ledger(row.id))
    if (state == VorsorgeCard.LedgerState.Empty || state == VorsorgeCard.LedgerState.Unsupported) return
    val title = localizedString("vorsorge.history.title")
    val isLoading = store.ledger(row.id).isLoading
    HLCard(title, Modifier.testTag("vorsorge.detail.history")) {
        when (state) {
            is VorsorgeCard.LedgerState.Loaded -> {
                EntryList(state.entries)
                if (state.hasMore) HLLoadMoreRow(hasMore = true, isLoading = isLoading) { Task { store.loadHistory(row.id) } }
            }
            is VorsorgeCard.LedgerState.Failed -> {
                EntryList(state.entries)
                HLEmptyNote(localizedString("vorsorge.history.failed"))
                HLButton(
                    localizedString("vorsorge.history.retry"), Modifier.testTag("vorsorge.detail.history.retry"), variant = HLButton.Variant.secondary, enabled = !isLoading,
                ) { Task { store.loadHistory(row.id, reset = !state.hasMore) } }
            }
            else -> Box(Modifier.fillMaxWidth().heightIn(min = 60.dp), Alignment.Center) { ProgressView(Modifier.semantics { contentDescription = title }) }
        }
    }
}

@Composable
private fun EntryList(entries: List<VorsorgeCard.LedgerEntry>) = Column {
    for (entry in entries) {
        key(entry.id) {
            HLRow(
                localizedString(entry.kindKey),
                Modifier.semantics(mergeDescendants = true) {},
                detail = HLRowDetail.text(localizedString(entry.sourceKey), localizedString(entry.punctualityKey), entry.unknownWireValue),
                value = HLDateFormat.date(entry.occurredAt),
                valueEmphasis = HLRowValue.Emphasis.setting,
            )
        }
    }
}

// inlined: detailRow, metricBody, screeningBody, screeningReferenceRow, freeTextBody, loadingState, bandByID, chartValueText: DetailBody and HistoryChart
// inlined: entryRow, loadMoreButton, retryButton, note, content: VorsorgeReminderLedgerSection
// inlined: onAppear: remember and LaunchedEffect
// inlined: HLLayout.cardGap 0 of 1, HLLayout.cardInset 0 of 1: HLPage has both
