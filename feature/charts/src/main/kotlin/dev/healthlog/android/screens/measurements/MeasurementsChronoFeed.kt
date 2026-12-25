package dev.healthlog.android.screens.measurements

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSettingsIconChip
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.bleeding
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.shortTitle
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.screens.measurements.MeasurementChronoModel.ChronoEntry
import dev.healthlog.android.screens.measurements.MeasurementChronoModel.ChronoFilter
import dev.healthlog.android.util.ProfileDay

/** The latest readings of every kind, the newest first, with a strip of the groups above them. A row leads to every reading of its kind. */
@Composable
internal fun MeasurementsChronoFeed(
    measurements: List<Measurement>,
    onChange: (List<Measurement>) -> Unit,
    repo: MeasurementsRepository,
    units: UnitPreferences,
    isLoading: Boolean,
    /** False brings the row back. */
    onDelete: suspend (Measurement) -> Boolean,
    onRefresh: suspend () -> Unit,
    openList: (MetricKind) -> Unit,
    logMeasurement: () -> Unit,
    above: @Composable () -> Unit,
    /** The server has a correction. */
    onCorrected: () -> Unit,
) {
    var selection: ChronoFilter by remember { mutableStateOf(ChronoFilter.All) }
    var editing: Measurement? by remember { mutableStateOf(null) }
    val chips = remember(measurements) { MeasurementChronoModel.chips(`for` = measurements) }
    val entries = remember(measurements, selection) { MeasurementChronoModel.entries(measurements, selection) }
    // The group of the last reading went with it.
    OnChange(chips) { _, now -> if (selection !in now) selection = ChronoFilter.All }
    val current by rememberUpdatedState(measurements)
    val delete: suspend (Measurement) -> Unit = { measurement ->
        val snapshot = current
        onChange(snapshot.filter { it.id != measurement.id })
        if (!onDelete(measurement)) onChange(snapshot)
    }
    HlPullToRefresh(action = onRefresh) {
        HLLazyPage {
            item(key = "mode") { HLLazyBlock { above() } }
            item(key = "strip") { HLLazyBlock { CategoryStrip(chips, selection) { selection = it } } }
            if (entries.isEmpty() && !isLoading) item(key = "empty") { HLLazyBlock { NoMeasurementsYet("measurements.chrono.empty", logMeasurement) } }
            hlSection(entries, key = { it.id }) { entry ->
                val open = { openList(entry.representative.kind) }
                val editable = entry.editableMeasurement
                if (editable == null) {
                    ChronoRow(entry, units, Modifier, open)
                } else {
                    MeasurementSwipeActions(editable, onEdit = { editing = it }, onDelete = delete) { row -> ChronoRow(entry, units, row, open) }
                }
            }
            item(key = "sync") { HLLazyBlock(Modifier.padding(top = HLSpace.sm)) { HLSyncStatusFooter(screenLoading = isLoading) } }
        }
    }
    Sheet(editing, onDismiss = { editing = null }) { reading ->
        EditMeasurementSheet(reading, repo, units, onSettled = onCorrected) { updated ->
            onChange(MeasurementChronoModel.replacing(updated, matching = reading.id, `in` = current))
            editing = null
        }
    }
}

/** One row that scrolls sideways: wrapped, a single chip stood alone on a second line. */
@Composable
private fun CategoryStrip(chips: List<ChronoFilter>, selection: ChronoFilter, onSelect: (ChronoFilter) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.testTag("measurements.chrono.strip").bleeding(HLLayout.pageMargin).horizontalScroll(rememberScrollState()).padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.sm),
        Arrangement.spacedBy(HLSpace.sm),
    ) {
        for (chip in chips) {
            key(chip) {
                HLChip(chip.label, isSelected = chip == selection, Modifier.testTag(chip.accessibilityIdentifier)) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(chip)
                }
            }
        }
    }
}

/** The symbol and the name of the kind, the time under it, the value at the right. Several of one minute are one line with their number. */
@Composable
private fun ChronoRow(entry: ChronoEntry, units: UnitPreferences, modifier: Modifier, open: () -> Unit) {
    val measurement = entry.representative
    val collapsed = entry.samples.takeIf { entry is ChronoEntry.Collapsed }
    val descriptor = measurement.kind.descriptor
    HLRowButton(open, modifier.testTag("measurements.chrono.row.${entry.id}")) {
        HLRow(
            descriptor.shortTitle,
            detail = HLRowDetail.text(
                HLDateFormat.appendingYearIfNeeded(measurement.recordedAt, "EEEdMMMjm", calendar = ProfileDay.calendar(ProfileDay.timeZone)),
                collapsed?.let { localizedString("%lld measurements this minute", it.size) },
                MeasurementRow.zoneHint(measurement),
            ),
            value = if (collapsed == null) {
                MeasurementChronoModel.formattedValue(measurement, units)
            } else {
                MeasurementChronoModel.collapsedValue(collapsed, MetricValueFormatter.unitSuffix(measurement.kind, units))
            },
        ) { HLSettingsIconChip(descriptor.sfSymbol, HLAccent.userBrandTint) }
    }
}

// inlined: categoryStrip, content, chronologicalNavigationRow: CategoryStrip, the list and ChronoRow
// inlined: performDelete: delete
// inlined: HLEmptyState, HLButton, t_no_measurements_yet_3906, t_log_a_measurement_6009, measurements.chrono.empty.log: NoMeasurementsYet in MeasurementsPickerScreen.kt
// inlined: MeasurementListScreen: MeasurementsDestinations
// inlined: hlFormRowSurface, hlRowLink: hlSection and the button of ChronoRow
