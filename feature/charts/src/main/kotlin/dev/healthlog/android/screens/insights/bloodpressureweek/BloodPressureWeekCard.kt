package dev.healthlog.android.screens.insights.bloodpressureweek

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCompactActionPair
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.unitSuffix
import dev.healthlog.android.repositories.completed
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.util.HLClock

/** The card of the blood pressure week. [onCapture] opens the form for the second reading, null for a reader who may not log. */
@Composable
fun BloodPressureWeekCard(week: BloodPressureWeek, units: UnitPreferences, onCapture: (() -> Unit)? = null) = HLCard(null) {
    if (week.status == BloodPressureWeek.Status.completed) {
        BloodPressureWeekResult(week, units)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            BloodPressureWeekDots(week.days, today = week.currentDay)
            if (onCapture != null && week.dueStep(at = HLClock.now()) != null) SecondReading(onCapture)
        }
    }
}

/** The line and the button of an ask on Home: what is due, and the way. */
@Composable
private fun SecondReading(capture: () -> Unit) = HLAdaptiveStack(Modifier.fillMaxWidth(), spacing = HLSpace.sm) { row ->
    Text(localizedString("bpWeek.second"), HLTextRole.rowTitle, row?.run { Modifier.weight(1f) } ?: Modifier)
    HLCompactActionPair(primaryTitle = localizedString("Log"), secondaryTitle = null, onPrimary = capture, onSecondary = {})
}

/** Seven days, morning over evening. At the accessibility text sizes the days stand below each other. */
@Composable
fun BloodPressureWeekDots(days: List<BloodPressureWeek.Day>, today: Int?) {
    val title = localizedString("bpWeek.title")
    val spoken = BloodPressureWeek.Part.entries.joinToString(". ") { "${BloodPressureWeekWording.part(it)}: ${BloodPressureWeekWording.spokenRow(it, days)}" }
    Box(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = title
            stateDescription = spoken
        },
    ) {
        if (LocalDynamicTypeSize.current.isAccessibilitySize) ByDay(days, today) else ByPart(days, today)
    }
}

/** Every line starts with the width of the longer name; the seven days share the rest. */
@Composable
private fun ByPart(days: List<BloodPressureWeek.Day>, today: Int?) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    PartLine(days, null) { Weekday(it, today) }
    BloodPressureWeek.Part.entries.forEach { part -> PartLine(days, part) { BloodPressureWeekDot(it.slot(part).state) } }
}

@Composable
private fun PartLine(days: List<BloodPressureWeek.Day>, shown: BloodPressureWeek.Part?, cell: @Composable (BloodPressureWeek.Day) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.padding(end = HLSpace.sm)) {
        BloodPressureWeek.Part.entries.forEach { part -> PartName(part, Modifier.alpha(if (part == shown) 1f else 0f)) }
    }
    days.forEach { day -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cell(day) } }
}

@Composable
private fun ByDay(days: List<BloodPressureWeek.Day>, today: Int?) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val lines = Modifier.width(IntrinsicSize.Max)
    val row = Modifier.height(scaledMetric(HLIconSize.lg, relativeTo = Font.TextStyle.body) + HLSpace.sm)
    Column(lines, verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Box(row)
        days.forEach { Box(row, contentAlignment = Alignment.CenterStart) { Weekday(it, today) } }
    }
    BloodPressureWeek.Part.entries.forEach { part ->
        Column(lines, verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Box(row, contentAlignment = Alignment.CenterStart) { PartName(part) }
            days.forEach { Box(row, contentAlignment = Alignment.CenterStart) { BloodPressureWeekDot(it.slot(part).state) } }
        }
    }
}

/** Today's name stands in the content ink. */
@Composable
private fun Weekday(day: BloodPressureWeek.Day, today: Int?) {
    val isToday = day.dayIndex == today
    val font = HLTextRole.rowSubtitle.font
    Text(
        BloodPressureWeekWording.weekday(day, abbreviated = true),
        font = if (isToday) font.weight(Font.Weight.semibold) else font,
        foregroundStyle = if (isToday) HLText.primary else HLText.secondary,
        lineLimit = 1,
        minimumScaleFactor = 0.7f,
    )
}

@Composable
private fun PartName(part: BloodPressureWeek.Part, modifier: Modifier = Modifier) =
    Text(BloodPressureWeekWording.part(part), HLTextRole.note, modifier, lineLimit = 1, minimumScaleFactor = 0.7f)

/** One dot: full for the pair, half for one reading, a strong ring for the part that is open, a line for a missed one. */
@Composable
fun BloodPressureWeekDot(state: BloodPressureWeek.Slot.State) = Image(
    BloodPressureWeekDot.symbol(state),
    Modifier.clearAndSetSemantics {},
    Font.hlIcon(HLIconSize.lg, if (state == BloodPressureWeek.Slot.State.open) Font.Weight.semibold else Font.Weight.regular),
    when (state) {
        BloodPressureWeek.Slot.State.upcoming -> HLText.tertiary
        BloodPressureWeek.Slot.State.missed -> HLText.secondary
        else -> HLText.primary
    },
)

object BloodPressureWeekDot {
    fun symbol(state: BloodPressureWeek.Slot.State): String = when (state) {
        BloodPressureWeek.Slot.State.upcoming, BloodPressureWeek.Slot.State.open -> "circle"
        BloodPressureWeek.Slot.State.one -> "circle.lefthalf.filled"
        BloodPressureWeek.Slot.State.complete -> "circle.fill"
        BloodPressureWeek.Slot.State.missed -> "minus"
    }
}

/** The server's means of a finished week, and beside them the value for readings at home with its source. */
@Composable
fun BloodPressureWeekResult(week: BloodPressureWeek, units: UnitPreferences) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    val summary = week.summary
    val overall = BloodPressureWeekWording.pair(summary.overall, units)
    // Beside a mean only: a value nobody can compare is none.
    val reference = if (summary.overall.systolic == null) null else BloodPressureWeekWording.citedReference(summary.reference)
    if (overall != null) {
        Column(Modifier.testTag("bpWeek.result.mean").semantics(mergeDescendants = true) {}) {
            Text(localizedString("bpWeek.mean"), HLTextRole.tileLabel)
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                Text(overall, HLTextRole.tileValue, Modifier.alignByBaseline())
                Text(units.bloodPressure.unitSuffix, HLTextRole.valueUnit, Modifier.alignByBaseline())
            }
        }
    } else {
        // Twelve counted readings are not enough when eight of them are from the mornings.
        val parts = summary.minPartReadings
        Text(
            if (parts != null) localizedString("bpWeek.tooFew.parts %lld", parts) else localizedString("bpWeek.tooFew %lld", summary.minReadings),
            HLTextRole.prose,
            Modifier.testTag("bpWeek.result.tooFew"),
        )
    }
    HLFactGroup {
        BloodPressureWeekWording.pair(summary.morning, units)?.let { HLFactRow(localizedString("insights.bpTimeOfDay.part.morning"), it) }
        BloodPressureWeekWording.pair(summary.evening, units)?.let { HLFactRow(localizedString("insights.bpTimeOfDay.part.evening"), it) }
        summary.pulse?.let { HLFactRow(localizedString("Pulse"), localizedString("insights.ecg.meta.bpmValue %lld", it)) }
        HLFactRow(localizedString("bpWeek.counted"), localizedString("bpWeek.counted.value %lld %lld", week.progress.countedReadings, week.progress.plannedReadings))
        reference?.let { HLFactRow(localizedString("bpWeek.reference"), BloodPressureWeekWording.pair(it.value.systolic, it.value.diastolic, units)) }
    }
    reference?.let { HLSourcesLink(it.topic) }
}
// inlined: tooFew, reference, overall, morning, evening: BloodPressureWeekResult
// inlined: secondReading, byPart, byDay, line, weekday, name, spoken, ink: the composables above
