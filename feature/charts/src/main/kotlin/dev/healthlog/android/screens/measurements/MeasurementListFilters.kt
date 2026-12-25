package dev.healthlog.android.screens.measurements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLIconButtonSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.measurementRowLabel
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant

/** What the list of one metric keeps. */
internal object MeasurementListFilter {
    /**
     * First the days, then the source, the range of values and the words. The
     * words are looked for in the note, the source, the device behind a relayed
     * reading, and the day and the month in both widths: "nov" and "november"
     * both find it.
     */
    fun apply(
        measurements: List<Measurement>,
        source: MeasurementSource?,
        query: String,
        valueMin: Double? = null,
        valueMax: Double? = null,
        dateFrom: Instant? = null,
        dateTo: Instant? = null,
        calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone),
    ): List<Measurement> {
        val inDays = applyDateRange(measurements, dateFrom, dateTo, calendar)
        val ofSource = if (source == null) inDays else inDays.filter { it.source == source }
        val inRange = applyValueRange(ofSource, valueMin, valueMax)
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return inRange
        return inRange.filter { measurement ->
            val date = measurement.recordedAt
            measurement.note?.lowercase()?.contains(needle) == true ||
                needle in sourceSearchLabel(measurement.source) ||
                // "withings" also finds the scale that came through a relay.
                measurement.origin?.searchText?.lowercase()?.contains(needle) == true ||
                needle in listOf(HLDateFormat.weekday(date, calendar = calendar), HLDateFormat.dayMonth(date, calendar = calendar), HLDateFormat.monthYear(date, calendar = calendar))
                    .joinToString(" ").lowercase()
        }
    }

    /** Both ends count. An open end is null, and a range that is turned around is turned back. Of a pressure the upper value is meant. */
    fun applyValueRange(measurements: List<Measurement>, valueMin: Double?, valueMax: Double?): List<Measurement> {
        if (valueMin == null && valueMax == null) return measurements
        val isTurned = valueMin != null && valueMax != null && valueMin > valueMax
        val low = if (isTurned) valueMax else valueMin
        val high = if (isTurned) valueMin else valueMax
        return measurements.filter {
            val value = it.value.primaryComponent
            // One that is no number would pass every comparison.
            value.isFinite() && (low == null || value >= low) && (high == null || value <= high)
        }
    }

    /** Whole days: the last one with everything in it. */
    fun applyDateRange(
        measurements: List<Measurement>,
        from: Instant?,
        to: Instant?,
        calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone),
    ): List<Measurement> {
        if (from == null && to == null) return measurements
        val isTurned = from != null && to != null && from > to
        val lower = (if (isTurned) to else from)?.let(calendar::startOfDay)
        val upper = (if (isTurned) from else to)?.let { calendar.dateByAddingDays(1, to = calendar.startOfDay(it)) }
        return measurements.filter { (lower == null || it.recordedAt >= lower) && (upper == null || it.recordedAt < upper) }
    }

    /** The sources that are there, in one order: devices, what was derived or sent in, what was typed. */
    fun availableSources(`in`: List<Measurement>): List<MeasurementSource> {
        val there = `in`.mapTo(mutableSetOf()) { it.source }
        return sourceOrder.filter { it in there }
    }

    private val sourceOrder = listOf(
        MeasurementSource.appleHealth, MeasurementSource.withings, MeasurementSource.whoop, MeasurementSource.fitbit, MeasurementSource.googleHealth,
        MeasurementSource.strava, MeasurementSource.oura, MeasurementSource.polar, MeasurementSource.nightscout, MeasurementSource.healthConnect,
        MeasurementSource.garmin, MeasurementSource.computed, MeasurementSource.telegram, MeasurementSource.mcp,
        MeasurementSource.external, MeasurementSource.manual, MeasurementSource.import_, MeasurementSource.unknown,
    )

    /** The words a source is found by, in English and in German. */
    private fun sourceSearchLabel(source: MeasurementSource): String = when (source) {
        MeasurementSource.appleHealth -> "apple health"
        MeasurementSource.withings -> "withings"
        MeasurementSource.whoop -> "whoop"
        MeasurementSource.fitbit -> "fitbit"
        MeasurementSource.googleHealth -> "google health"
        MeasurementSource.strava -> "strava"
        MeasurementSource.oura -> "oura"
        MeasurementSource.polar -> "polar"
        MeasurementSource.nightscout -> "nightscout"
        MeasurementSource.healthConnect -> "health connect"
        MeasurementSource.garmin -> "garmin"
        MeasurementSource.telegram -> "telegram"
        MeasurementSource.mcp -> "mcp"
        MeasurementSource.external -> "external extern"
        MeasurementSource.manual -> "manual manuell"
        MeasurementSource.computed -> "computed berechnet"
        MeasurementSource.import_ -> "import"
        MeasurementSource.unknown -> "unknown unbekannt"
    }
}

/** "All" and one chip for each source there is. */
@Composable
internal fun SourceFilterChips(available: List<MeasurementSource>, selection: MeasurementSource?, onSelect: (MeasurementSource?) -> Unit) =
    HLFlowLayout(Modifier.fillMaxWidth()) {
        HLChip(localizedString("All"), isSelected = selection == null) { onSelect(null) }
        for (source in available) HLChip(source.measurementRowLabel, isSelected = selection == source) { onSelect(if (selection == source) null else source) }
    }

internal object ValueRangeFilterControl {
    fun isActive(minText: String, maxText: String): Boolean = minText.isNotBlank() || maxText.isNotBlank()

    /** Typed, but no number. An empty field is an open end and no mistake. */
    fun isUnparseable(text: String): Boolean = text.trimmingWhitespaces().let { it.isNotEmpty() && LocaleDecimalParser.parse(it) == null }
}

/** One row that unfolds to the two ends of a range. The ends are texts, so a half typed number does not trap the field. */
@Composable
internal fun ValueRangeFilterControl(
    isExpanded: Boolean,
    onToggle: () -> Unit,
    minText: String,
    onMin: (String) -> Unit,
    maxText: String,
    onMax: (String) -> Unit,
    unit: String,
) {
    val haptics = LocalHapticFeedback.current
    val isActive = ValueRangeFilterControl.isActive(minText, maxText)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        FilterRow(localizedString("Value range"), "slider.horizontal.3", isActive, isExpanded, "measurements.list.valueRange.toggle", onToggle)
        if (!isExpanded) return@Column
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            RangeField(localizedString("Min"), minText, onMin, "measurements.list.valueRange.min")
            Text(localizedString("range.separator.to"), foregroundStyle = HLText.secondary)
            RangeField(localizedString("Max"), maxText, onMax, "measurements.list.valueRange.max")
            if (unit.isNotEmpty()) Text(unit, HLTextRole.compactUnit)
            if (isActive) {
                HLIconButton("xmark.circle.fill", localizedString("Clear value range"), size = HLIconButtonSize.inline) {
                    onMin("")
                    onMax("")
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            }
        }
        if (ValueRangeFilterControl.isUnparseable(minText) || ValueRangeFilterControl.isUnparseable(maxText)) {
            Text(localizedString("measurements.list.valueRange.invalid"), HLTextRole.rowStatus, Modifier.testTag("measurements.list.valueRange.invalid"), status = HLColor.statusBad)
        }
    }
}

@Composable
private fun RowScope.RangeField(prompt: String, text: String, onChange: (String) -> Unit, identifier: String) = Box(
    Modifier.weight(1f, fill = false).widthIn(max = 96.dp).background(HLColor.surface, Capsule).padding(horizontal = HLSpace.sm, vertical = HLSpace.xs),
) {
    TextField(
        prompt, text, onChange, Modifier.testTag(identifier), Font.hlBody,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), multilineTextAlignment = TextAlign.Center,
    )
}

@Composable
private fun FilterRow(title: String, symbol: String, isActive: Boolean, isExpanded: Boolean, identifier: String, onToggle: () -> Unit) =
    HLRowButton(onToggle, Modifier.testTag(identifier)) {
        HLRow(title, detail = if (isActive) localizedString("Active") else null, accessory = HLRowAccessory.Expand(isExpanded)) { HLRowGlyph(symbol) }
    }

/** The same for the days. Most often only the first one is set: everything since the last check-up. */
@Composable
internal fun DateRangeFilterControl(isExpanded: Boolean, onToggle: () -> Unit, from: Instant?, onFrom: (Instant?) -> Unit, to: Instant?, onTo: (Instant?) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val isActive = from != null || to != null
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        FilterRow(localizedString("measurements.list.dateRange.label"), "calendar", isActive, isExpanded, "measurements.list.dateRange.toggle", onToggle)
        if (!isExpanded) return@Column
        Bound(localizedString("measurements.list.dateRange.from"), from, onFrom, "measurements.list.dateRange.from")
        Bound(localizedString("measurements.list.dateRange.to"), to, onTo, "measurements.list.dateRange.to")
        if (isActive) {
            HLLinkButton(
                localizedString("measurements.list.dateRange.clear"), Modifier.testTag("measurements.list.dateRange.clear"), systemImage = "xmark",
                alignment = HLLinkButton.Alignment.leading,
            ) {
                onFrom(null)
                onTo(null)
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }
}

/** An end that is not set says so. Filled with today it would look as if it narrowed the list. */
@Composable
private fun Bound(label: String, date: Instant?, onChange: (Instant?) -> Unit, identifier: String) {
    if (date != null) {
        Row(Modifier.fillMaxWidth().testTag(identifier), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            DatePicker(date, onChange, Modifier.weight(1f), displayedComponents = setOf(DatePickerComponent.date), zone = ProfileDay.timeZone) { HLRowTitle(label) }
            HLIconButton("xmark.circle.fill", localizedString("measurements.list.dateRange.clearBound"), size = HLIconButtonSize.inline) { onChange(null) }
        }
    } else {
        Button({ onChange(HLClock.now()) }, Modifier.testTag(identifier), style = HLPressableButtonStyle.hlRow) {
            Row(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                Text(label, HLTextRole.rowSubtitle, Modifier.weight(1f))
                Text(localizedString("measurements.list.dateRange.unset"), HLTextRole.rowSubtitle, status = HLText.tertiary)
            }
        }
    }
}

/** There are readings, and none passes the filters. */
@Composable
internal fun NoMatchesState() = HLEmptyState("magnifyingglass", localizedString("No matches"), Modifier.testTag("measurements.list.noMatches"))

// omitted: focusedField, Field, Done, HLControlWord.done: the keyboard of Android has a key that puts it away
// inlined: clearTick, haptic: the tick stands at the two buttons that clear
// inlined: hlPressable: HLPressableButtonStyle.hlRow
