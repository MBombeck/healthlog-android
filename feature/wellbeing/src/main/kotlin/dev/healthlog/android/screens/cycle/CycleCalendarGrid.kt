package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.ColorScheme
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.DynamicTypeSizeLimit
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAppearance
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.cycle.CalendarDayDTO
import dev.healthlog.android.screens.shared.weekdaySymbols
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observedDisplayFirstWeekday
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

internal object CycleCalendarGrid {
    /** Null for the cells before the first of the month. */
    data class GridCell(val dayNumber: Int, val key: String)

    /** One month, begun on the day the week begins with. */
    fun cells(month: Instant, firstWeekday: Int, calendar: Calendar = Calendar.current): List<GridCell?> {
        val first = calendar.day(month).withDayOfMonth(1)
        val start = calendar.date(first.year, first.monthValue, 1)
        val leading = HLWeekStart.rowIndex(of = calendar.weekday(start), first = firstWeekday)
        return List(leading) { null } + (0 until first.lengthOfMonth()).map { GridCell(it + 1, ProfileDay.key(calendar.dateByAddingDays(it, to = start), calendar.timeZone)) }
    }

    /** "Thursday, December 24", and that it is today. iOS 1.7 says "24": a month of numbers, and not one of them today. */
    fun spokenDay(key: String, isToday: Boolean): String {
        val day = tryOrNull { LocalDate.parse(key) } ?: return key
        val date = LocaleFormats.current.date(day.atStartOfDay(ZoneOffset.UTC).toInstant(), "EEEEdMMMM", Locale.getDefault(), ZoneOffset.UTC)
        return if (isToday) "${localized("Today")}, $date" else date
    }

    /** The day with everything its marks say. */
    fun accessibilityLabel(day: String, dto: CalendarDayDTO?, suppressFertility: Boolean = false): String {
        if (dto == null) return day
        return listOfNotNull(
            day,
            when {
                dto.isPeriodLogged -> localized("cycle.calendar.a11y.periodLogged")
                dto.isPredictedPeriod -> localized("cycle.calendar.a11y.predictedPeriod")
                else -> null
            },
            when {
                suppressFertility -> null
                dto.isPredictedOvulation -> localized("cycle.calendar.a11y.ovulation")
                dto.isFertileWindow -> localized("cycle.calendar.a11y.fertile")
                else -> null
            },
            if (dto.hasSymptoms) localized("cycle.calendar.a11y.symptoms") else null,
            if (dto.sexualActivity) localized("cycle.calendar.a11y.intercourse") else null,
        ).plus(otherEntryLabels(dto)).joinToString(", ")
    }

    /** What a day holds that has no mark of its own. */
    fun otherEntryLabels(dto: CalendarDayDTO): List<String> = listOfNotNull(
        "cycle.capture.intermenstrualBleeding.label".takeIf { dto.intermenstrualBleeding },
        "cycle.capture.bbt.label".takeIf { dto.basalBodyTempC != null },
        "cycle.capture.ovulation.label".takeIf { dto.ovulationTest != null },
        "cycle.capture.mucus.label".takeIf { dto.cervicalMucus != null },
        "cycle.capture.cervix.header".takeIf { dto.cervixPosition != null || dto.cervixFirmness != null || dto.cervixOpening != null },
        "cycle.capture.pregnancyTest.label".takeIf { dto.pregnancyTest != null },
        "cycle.capture.progesteroneTest.label".takeIf { dto.progesteroneTest != null },
        "cycle.capture.contraceptive.label".takeIf { dto.contraceptive != null },
        "cycle.capture.note.header".takeIf { dto.hasNote },
    ).map { localized(it) }

    /** The letters over the columns, in the language of the reader. */
    fun weekdaySymbols(locale: Locale, firstWeekday: Int = 2): List<String> = HLWeekStart.rotated(weekdaySymbols("ccccc", locale), first = firstWeekday)
}

/** A month with a mark for everything a day holds. A tap opens the day. */
@Composable
internal fun CycleCalendarGrid(days: List<CalendarDayDTO>, month: Instant, today: String, suppressFertility: Boolean = false, onSelectDay: (String) -> Unit) {
    // Monday as always, or what the account chose.
    val firstWeekday = HLWeekStart.observedDisplayFirstWeekday(fallback = 2)
    val byDate = remember(days) { days.associateBy { it.date } }
    val symbols = CycleCalendarGrid.weekdaySymbols(LocalConfiguration.current.locales[0], firstWeekday)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            for (symbol in symbols) Text(symbol, Modifier.weight(1f), Font.hlCaption, HLText.tertiary, multilineTextAlignment = TextAlign.Center)
        }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            for (week in CycleCalendarGrid.cells(month, firstWeekday).chunked(7)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
                    for (cell in week) {
                        val place = Modifier.weight(1f).height(cellHeight)
                        if (cell == null) Spacer(place) else CycleDayCell(cell, byDate[cell.key], isToday = cell.key == today, suppressFertility, place) { onSelectDay(cell.key) }
                    }
                    repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private val cellHeight = 40.dp

@Composable
private fun CycleDayCell(cell: CycleCalendarGrid.GridCell, dto: CalendarDayDTO?, isToday: Boolean, suppressFertility: Boolean, modifier: Modifier, action: () -> Unit) {
    val spoken = CycleCalendarGrid.accessibilityLabel(CycleCalendarGrid.spokenDay(cell.key, isToday), dto, suppressFertility)
    Column(
        modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = action).clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            onClick { action(); true }
        },
        Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(30.dp), Alignment.Center) {
            when {
                dto == null -> Unit
                dto.isPeriodLogged -> CycleMarkerSwatch(CycleMarkerSwatch.Kind.periodLogged, Modifier.fillMaxSize())
                dto.isPredictedPeriod -> CycleMarkerSwatch(CycleMarkerSwatch.Kind.predictedPeriod, Modifier.fillMaxSize())
                suppressFertility -> Unit
                dto.isPredictedOvulation -> CycleMarkerSwatch(CycleMarkerSwatch.Kind.ovulation, Modifier.fillMaxSize())
                dto.isFertileWindow -> CycleMarkerSwatch(CycleMarkerSwatch.Kind.fertile, Modifier.fillMaxSize())
            }
            if (isToday) CycleMarkerSwatch(CycleMarkerSwatch.Kind.today, Modifier.fillMaxSize())
            // The number stays inside its circle, which does not grow.
            DynamicTypeSizeLimit(DynamicTypeSize.xxxLarge) {
                Text(
                    "${cell.dayNumber}", font = Font.hlSubhead.monospacedDigit().weight(if (isToday) Font.Weight.bold else Font.Weight.regular),
                    foregroundStyle = if (isToday) HLText.primary else HLText.secondary, lineLimit = 1, minimumScaleFactor = 0.6f,
                )
            }
        }
        Row(Modifier.height(6.dp), Arrangement.spacedBy(2.dp)) {
            if (dto?.hasSymptoms == true) CycleMarkerSwatch(CycleMarkerSwatch.Kind.symptoms, Modifier.size(6.dp), isSmall = true)
            if (dto?.sexualActivity == true) CycleMarkerSwatch(CycleMarkerSwatch.Kind.intercourse, Modifier.size(6.dp))
            if (dto != null && CycleCalendarGrid.otherEntryLabels(dto).isNotEmpty()) CycleMarkerSwatch(CycleMarkerSwatch.Kind.otherEntries, Modifier.size(6.dp))
        }
    }
}

internal object CycleMarkerSwatch {
    enum class Kind {
        periodLogged,
        predictedPeriod,
        fertile,
        ovulation,

        /** A hollow diamond. */
        symptoms,

        /** A filled one. */
        intercourse,

        /** A hollow ring. */
        otherEntries,
        today,
    }

    /** Fills the place it is given. The grid and the legend draw with this one, so they cannot differ. */
    fun DrawScope.draw(kind: Kind, scheme: ColorScheme, isSmall: Boolean) {
        val dark = scheme == ColorScheme.dark
        val menstrual = CyclePhasePalette.tint(CyclePhasePalette.Phase.menstrual, scheme)
        val fertile = CyclePhasePalette.tint(CyclePhasePalette.Phase.follicular, scheme)
        when (kind) {
            Kind.periodLogged -> drawCircle(menstrual.opacity(if (dark) 0.42 else 0.32))
            Kind.predictedPeriod ->
                drawCircle(menstrual.opacity(0.85), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 2.5.dp.toPx()))))
            Kind.fertile -> if (dark) {
                drawCircle(fertile.opacity(0.24))
            } else {
                // On paper a fuller wash and a darker edge, or it would be lost.
                drawCircle(fertile.opacity(0.36))
                drawCircle(CyclePhasePalette.fertileEdgeLight, style = Stroke(1.2.dp.toPx()))
            }
            Kind.ovulation -> drawCircle(fertile.opacity(0.95), style = Stroke(1.8.dp.toPx()))
            Kind.symptoms -> if (isSmall) {
                drawPath(diamond(0f), HLText.secondary, style = Stroke(1.dp.toPx()))
            } else {
                drawPath(diamond(2.dp.toPx()), HLText.secondary, style = Stroke(1.2.dp.toPx()))
            }
            Kind.intercourse -> drawPath(diamond(0f), CyclePhasePalette.tint(CyclePhasePalette.Phase.luteal, scheme))
            Kind.otherEntries -> drawCircle(HLText.secondary, style = Stroke(1.dp.toPx()))
            Kind.today -> drawCircle(HLText.primary.opacity(0.6), style = Stroke(1.3.dp.toPx()))
        }
    }

    private fun DrawScope.diamond(inset: Float): Path = Path().apply {
        moveTo(center.x, inset)
        lineTo(size.width - inset, center.y)
        lineTo(center.x, size.height - inset)
        lineTo(inset, center.y)
        close()
    }
}

/** One mark of the calendar. [isSmall] under a number, larger in the legend. */
@Composable
internal fun CycleMarkerSwatch(kind: CycleMarkerSwatch.Kind, modifier: Modifier = Modifier, isSmall: Boolean = false) {
    val scheme = HLAppearance.colorScheme
    Spacer(modifier.drawBehind { with(CycleMarkerSwatch) { draw(kind, scheme, isSmall) } })
}

// inlined: SymptomGlyph, shape, menstrual, background, markers: `draw`
// inlined: gridCells, weekdayHeader, headerSymbols, cellView, dayKey, columns: in the grid
// inlined: blank, id: a cell is null where there is no day, and its place is its position
