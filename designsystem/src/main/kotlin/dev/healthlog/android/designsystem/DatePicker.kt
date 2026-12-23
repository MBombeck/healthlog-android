package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** `DatePickerComponents` */
enum class DatePickerComponent { date, hourAndMinute }

/**
 * `DatePicker(selection:in:displayedComponents:)` in the compact style: the
 * label, and the date and the time each on a capsule that opens a calendar or
 * the wheels. From the accessibility sizes on the capsules stand under the
 * label (`HLAdaptiveDatePickerStyle`). Without a [label] only the capsules.
 */
@Composable
fun DatePicker(
    selection: Instant,
    onChange: (Instant) -> Unit,
    modifier: Modifier = Modifier,
    displayedComponents: Set<DatePickerComponent> = setOf(DatePickerComponent.date, DatePickerComponent.hourAndMinute),
    earliest: Instant? = null,
    latest: Instant? = null,
    zone: ZoneId = HLClock.zone(),
    enabled: Boolean = true,
    /** What the capsules are called, where there is no label beside them. */
    spokenLabel: String? = null,
    label: (@Composable () -> Unit)? = null,
) {
    val capsules = @Composable { DateCapsules(selection, onChange, displayedComponents, earliest, latest, zone, enabled, spokenLabel) }
    if (label == null) {
        Box(modifier) { capsules() }
    } else if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            label()
            capsules()
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { label() }
            capsules()
        }
    }
}

@Composable
private fun DateCapsules(
    selection: Instant,
    onChange: (Instant) -> Unit,
    components: Set<DatePickerComponent>,
    earliest: Instant?,
    latest: Instant?,
    zone: ZoneId,
    enabled: Boolean,
    spokenLabel: String?,
) {
    val locale = LocalConfiguration.current.locales[0]
    val shown = selection.atZone(zone)
    fun change(date: LocalDate, time: LocalTime) {
        var next = ZonedDateTime.of(date, time, zone).toInstant()
        if (earliest != null && next < earliest) next = earliest
        if (latest != null && next > latest) next = latest
        onChange(next)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        if (DatePickerComponent.date in components) {
            DateCapsule(LocaleFormats.current.date(selection, "yMMMd", locale, zone), enabled, spokenLabel) {
                CalendarMonth(shown.toLocalDate(), earliest?.atZone(zone)?.toLocalDate(), latest?.atZone(zone)?.toLocalDate(), HLClock.now().atZone(zone).toLocalDate(), locale) {
                    // The calendar stays until a tap beside it, as on iOS.
                    change(it, shown.toLocalTime())
                }
            }
        }
        if (DatePickerComponent.hourAndMinute in components) {
            DateCapsule(LocaleFormats.current.date(selection, "jm", locale, zone), enabled, spokenLabel) {
                TimeWheels(shown.toLocalTime(), locale) { change(shown.toLocalDate(), it) }
            }
        }
    }
}

@Composable
private fun DateCapsule(text: String, enabled: Boolean, spokenLabel: String?, panel: @Composable () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        Button(
            { isOpen = true },
            Modifier.semantics {
                if (spokenLabel != null) {
                    contentDescription = spokenLabel
                    stateDescription = text
                }
            },
            enabled,
        ) {
            Box(
                Modifier.background(SystemColor.tertiarySystemFill, Capsule).heightIn(min = 34.dp).padding(horizontal = HLSpace.md, vertical = HLSpace.xs),
                contentAlignment = Alignment.Center,
            ) { Text(text, font = Font.hlBody, foregroundStyle = if (isOpen) HLText.primary else SystemColor.label, lineLimit = 1) }
        }
        if (isOpen) {
            val gap = with(LocalDensity.current) { HLSpace.sm.roundToPx() }
            val room = with(LocalDensity.current) { PopupShadowRoom.roundToPx() }
            Popup(remember(gap, room) { PanelPosition(gap, room) }, onDismissRequest = { isOpen = false }, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
                val shape = RoundedRectangle(HLRadius.xxl)
                Box(
                    Modifier
                        .closesBeside { isOpen = false }
                        .padding(PopupShadowRoom)
                        .hlShadow(ShadowToken(Color.Black.opacity(0.18), radius = 20.dp, x = 0.dp, y = 8.dp), shape)
                        .clip(shape)
                        .background(HLColor.surfaceElevated)
                        .strokeBorder(HLColor.separator.opacity(0.6), 0.5.dp, shape)
                        .closesBeside {},
                ) { panel() }
            }
        }
    }
}

/** One month: seven columns from the language's first day of the week, a circle on the chosen day. */
@Composable
private fun CalendarMonth(selected: LocalDate, earliest: LocalDate?, latest: LocalDate?, today: LocalDate, locale: Locale, onSelect: (LocalDate) -> Unit) {
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    // A Sunday in UTC, for the names of the days.
    val names = remember(locale) {
        (0L until 7).map { LocaleFormats.current.date(LocalDate.of(2026, 1, 4).plusDays(firstDay.value % 7 + it).atStartOfDay(utc).toInstant(), "ccccc", locale, utc) }
    }
    Column(Modifier.width(320.dp).padding(HLSpace.lg), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                LocaleFormats.current.date(month.atDay(1).atStartOfDay(utc).toInstant(), "yMMMM", locale, utc),
                Modifier.weight(1f).padding(start = HLSpace.sm),
                Font.hlHeadline,
                SystemColor.label,
            )
            MonthButton("chevron.left", stringResource(R.string.calendar_previous_month), earliest == null || month > YearMonth.from(earliest)) { month = month.minusMonths(1) }
            MonthButton("chevron.right", stringResource(R.string.calendar_next_month), latest == null || month < YearMonth.from(latest)) { month = month.plusMonths(1) }
        }
        HLEqualWidthRow(0.dp) {
            for (name in names) Text(name, Modifier.clearAndSetSemantics {}, Font.hlFootnote.weight(Font.Weight.semibold), SystemColor.tertiaryLabel, multilineTextAlignment = TextAlign.Center)
        }
        val leading = (month.atDay(1).dayOfWeek.value - firstDay.value + 7) % 7
        val cells = List(leading) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        for (week in cells.chunked(7)) {
            HLEqualWidthRow(0.dp) {
                for (day in week + List(7 - week.size) { null }) {
                    if (day == null) Box(Modifier.height(40.dp)) else DayCell(day, day == selected, day == today, (earliest == null || day >= earliest) && (latest == null || day <= latest), locale) { onSelect(day) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: LocalDate, isSelected: Boolean, isToday: Boolean, isEnabled: Boolean, locale: Locale, action: () -> Unit) {
    val spoken = LocaleFormats.current.date(day.atStartOfDay(utc).toInstant(), "EEEEdMMMM", locale, utc)
    Button(
        action,
        Modifier.semantics {
            contentDescription = spoken
            if (isSelected) selected = true
        },
        isEnabled,
    ) {
        Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(40.dp).background(if (isSelected) HLText.primary else Color.Transparent, Circle), contentAlignment = Alignment.Center) {
                Text(
                    day.dayOfMonth.toString(),
                    font = Font.system(19.dp, if (isSelected || isToday) Font.Weight.semibold else Font.Weight.regular),
                    foregroundStyle = when {
                        isSelected -> HLSurface.primary
                        !isEnabled -> SystemColor.tertiaryLabel
                        isToday -> HLText.primary
                        else -> SystemColor.label
                    },
                )
            }
        }
    }
}

@Composable
private fun MonthButton(symbol: String, label: String, enabled: Boolean, action: () -> Unit) = Button(action, Modifier.semantics { contentDescription = label }, enabled) {
    Box(Modifier.size(HLHitTarget.minimum), contentAlignment = Alignment.Center) {
        Image(symbol, font = Font.hlHeadline, foregroundStyle = if (enabled) HLText.primary else SystemColor.tertiaryLabel)
    }
}

private val utc: ZoneId = ZoneId.of("UTC")

/** Hours and minutes on wheels, with a third one for the half of the day where the language counts to twelve. */
@Composable
private fun TimeWheels(time: LocalTime, locale: Locale, onChange: (LocalTime) -> Unit) {
    fun written(hour: Int, skeleton: String) = LocaleFormats.current.date(LocalDate.of(2026, 1, 4).atTime(hour, 0).atZone(utc).toInstant(), skeleton, locale, utc)
    // A clock of 24 hours writes 13 for one in the afternoon.
    val countsToTwelve = remember(locale) { "13" !in written(13, "j") }
    Row(Modifier.padding(horizontal = HLSpace.lg, vertical = HLSpace.sm), horizontalArrangement = Arrangement.Center) {
        val afternoon = time.hour >= 12
        if (countsToTwelve) {
            Wheel(listOf("12") + (1..11).map(Int::toString), time.hour % 12) { onChange(time.withHour(it + if (afternoon) 12 else 0)) }
        } else {
            Wheel((0..23).map { it.toString().padStart(2, '0') }, time.hour) { onChange(time.withHour(it)) }
        }
        Wheel((0..59).map { it.toString().padStart(2, '0') }, time.minute) { onChange(time.withMinute(it)) }
        if (countsToTwelve) {
            Wheel(listOf(written(9, "a"), written(15, "a")), if (afternoon) 1 else 0) { onChange(time.withHour(time.hour % 12 + it * 12)) }
        }
    }
}

/** One wheel: five rows, the chosen one in the middle on a soft band, one tick for each row that passes. */
@Composable
private fun Wheel(values: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val haptics = LocalHapticFeedback.current
    val select by rememberUpdatedState(onSelect)
    val shown by rememberUpdatedState(selected)
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > state.layoutInfo.visibleItemsInfo.firstOrNull()?.size.orZero() / 2) 1 else 0 }
            .distinctUntilChanged()
            .filter { state.isScrollInProgress }
            .collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.filter { !it }.collect { if (state.firstVisibleItemIndex != shown) select(state.firstVisibleItemIndex.coerceIn(values.indices)) }
    }
    val middle by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
    Box(Modifier.width(72.dp).height(ROW * 5), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(ROW).background(SystemColor.tertiarySystemFill, RoundedRectangle(HLRadius.sm)))
        LazyColumn(
            Modifier.fillMaxWidth().height(ROW * 5).clearAndSetSemantics {
                stateDescription = values[selected]
                progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..values.lastIndex.toFloat(), values.size - 2)
                setProgress {
                    onSelect(it.toInt().coerceIn(values.indices))
                    true
                }
            },
            state = state,
            contentPadding = PaddingValues(vertical = ROW * 2),
            flingBehavior = rememberSnapFlingBehavior(state),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(values.size) { index ->
                Box(Modifier.height(ROW), contentAlignment = Alignment.Center) {
                    val distance = abs(index - middle)
                    Text(values[index], font = Font.system(23.dp).monospacedDigit(), foregroundStyle = SystemColor.label.opacity(1f - 0.3f * distance.coerceAtMost(2)))
                }
            }
        }
    }
}

private fun Int?.orZero(): Int = this ?: 0

private val ROW = 34.dp

/** Beside the capsule and inside the window; [room] around the panel is for its shadow and may reach past the window. */
private class PanelPosition(private val gap: Int, private val room: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val width = popupContentSize.width - room * 2
        val height = popupContentSize.height - room * 2
        val x = (anchorBounds.right - width).coerceIn(gap, maxOf(gap, windowSize.width - width - gap))
        val below = anchorBounds.bottom + gap
        val y = if (below + height <= windowSize.height) below else maxOf(0, anchorBounds.top - gap - height)
        return IntOffset(x - room, y - room)
    }
}
