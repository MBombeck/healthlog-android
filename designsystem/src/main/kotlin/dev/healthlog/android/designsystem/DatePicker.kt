package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.WallTime
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/** The first day of `\.calendar`, where somebody has named one. Null: the language decides. */
val LocalCalendarFirstDay = compositionLocalOf<DayOfWeek?> { null }

/** `DatePickerComponents` */
enum class DatePickerComponent { date, hourAndMinute }

/**
 * `DatePicker(selection:in:displayedComponents:)` in the compact style: the
 * label, and the date and the time each on a capsule that opens a calendar or
 * the wheels. From the accessibility sizes on the capsules stand under the
 * label (`HLAdaptiveDatePickerStyle`). Without a [label] only the capsules.
 *
 * Chosen in the zone of the profile. Where the phone shows another time, a time
 * says whose it is. [stored] is the moment that is being changed, see [WallTime].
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
    stored: Instant? = null,
    enabled: Boolean = true,
    /** What the capsules are called, where there is no label beside them. */
    spokenLabel: String? = null,
    label: (@Composable () -> Unit)? = null,
) {
    KeepsProfileTimeZone()
    val stacked = label != null && LocalDynamicTypeSize.current.isAccessibilitySize
    val zoneNote = if (DatePickerComponent.hourAndMinute in displayedComponents) ReadingTimeZone.note(at = selection, zone = zone) else null
    val capsules = @Composable { DateCapsules(selection, onChange, displayedComponents, earliest, latest, zone, stored, enabled, spokenLabel) }
    val note = @Composable { if (zoneNote != null) Text(zoneNote, HLTextRole.footnote, Modifier.testTag("datePicker.zone")) }
    if (label == null) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            capsules()
            note()
        }
    } else if (stacked) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            label()
            capsules()
            note()
        }
    } else {
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.End) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { label() }
                capsules()
            }
            note()
        }
    }
}

/** The zone of the profile stays the one of this moment while this is on the screen, see [ProfileTimeZoneBox.hold]. */
@Composable
internal fun KeepsProfileTimeZone() = DisposableEffect(Unit) {
    val letGo = ProfileTimeZoneBox.shared.hold()
    onDispose { letGo() }
}

/** `.datePickerStyle(.graphical)`: the month stands open over the whole width, and under it a row with the time on a capsule. */
@Composable
fun GraphicalDatePicker(
    selection: Instant,
    onChange: (Instant) -> Unit,
    modifier: Modifier = Modifier,
    earliest: Instant? = null,
    latest: Instant? = null,
    zone: ZoneId = HLClock.zone(),
    stored: Instant? = null,
) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    val shown = selection.atZone(zone)
    CalendarMonth(
        shown.toLocalDate(), earliest?.atZone(zone)?.toLocalDate(), latest?.atZone(zone)?.toLocalDate(), HLClock.now().atZone(zone).toLocalDate(),
        LocalConfiguration.current.locales[0], Modifier.fillMaxWidth(),
    ) { date ->
        var next = WallTime.instant(date, shown.toLocalTime(), zone, stored)
        if (earliest != null && next < earliest) next = earliest
        if (latest != null && next > latest) next = latest
        onChange(next)
    }
    // The word the system puts there on iOS.
    val time = localizedString("sleep.hypnogram.a11y.axis.time")
    DatePicker(
        selection, onChange, displayedComponents = setOf(DatePickerComponent.hourAndMinute), earliest = earliest, latest = latest, zone = zone, stored = stored, spokenLabel = time,
    ) { Text(time, Modifier.semantics { hideFromAccessibility() }, Font.hlBody, SystemColor.label) }
}

/** `Picker { }.pickerStyle(.wheel)`: a few values on one wheel over the whole width. */
@Composable
fun WheelPicker(title: String, options: List<String>, selection: Int, onSelect: (Int) -> Unit, identifier: String? = null) =
    Wheels(Modifier.fillMaxWidth()) { Wheel(options, selection, name = title, identifier = identifier, onSelect = onSelect) }

@Composable
private fun DateCapsules(
    selection: Instant,
    onChange: (Instant) -> Unit,
    components: Set<DatePickerComponent>,
    earliest: Instant?,
    latest: Instant?,
    zone: ZoneId,
    stored: Instant?,
    enabled: Boolean,
    spokenLabel: String?,
) {
    val locale = LocalConfiguration.current.locales[0]
    val shown = selection.atZone(zone)
    fun change(date: LocalDate, time: LocalTime) {
        var next = WallTime.instant(date, time, zone, stored)
        if (earliest != null && next < earliest) next = earliest
        if (latest != null && next > latest) next = latest
        onChange(next)
    }
    // On a narrow phone and in a large font the time goes under the date.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        if (DatePickerComponent.date in components) {
            DateCapsule(LocaleFormats.current.date(selection, "yMMMd", locale, zone), enabled, spokenLabel) {
                CalendarMonth(shown.toLocalDate(), earliest?.atZone(zone)?.toLocalDate(), latest?.atZone(zone)?.toLocalDate(), HLClock.now().atZone(zone).toLocalDate(), locale) {
                    // The calendar stays until a tap beside it, as on iOS.
                    change(it, shown.toLocalTime())
                }
            }
        }
        if (DatePickerComponent.hourAndMinute in components) {
            // `Locale.current` with the hours the phone is set to; the account's format has no say in a control of the system.
            val clock = DeviceLocale.clock(locale)
            DateCapsule(LocaleFormats.current.date(selection, "jm", clock, zone), enabled, spokenLabel) {
                TimeWheels(shown.toLocalTime(), clock) { change(shown.toLocalDate(), it) }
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
                        .background(hlGlassSolid)
                        .strokeBorder(HLColor.separator.opacity(0.6), 0.5.dp, shape)
                        .closesBeside {},
                ) { panel() }
            }
        }
    }
}

/**
 * One month: seven columns from the language's first day of the week, a circle
 * on the chosen day. A swipe turns the page, and the title opens the wheels for
 * a month and a year that are far away.
 */
@Composable
private fun CalendarMonth(
    selected: LocalDate,
    earliest: LocalDate?,
    latest: LocalDate?,
    today: LocalDate,
    locale: Locale,
    modifier: Modifier = Modifier.width(320.dp).padding(HLSpace.lg),
    onSelect: (LocalDate) -> Unit,
) {
    val first = remember { minOf(YearMonth.from(selected), YearMonth.from(earliest ?: selected.minusYears(100))) }
    val last = remember { maxOf(YearMonth.from(selected), YearMonth.from(latest ?: selected.plusYears(100))) }
    fun page(of: YearMonth): Int = ChronoUnit.MONTHS.between(first, of).toInt()
    val pager = rememberPagerState(initialPage = page(YearMonth.from(selected))) { page(last) + 1 }
    val month = first.plusMonths(pager.currentPage.toLong())
    var choosesMonth by remember { mutableStateOf(false) }
    val turning = rememberCoroutineScope()
    val chooseMonth = stringResource(R.string.calendar_choose_month)
    val firstDay = LocalCalendarFirstDay.current ?: WeekFields.of(locale).firstDayOfWeek
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Row(Modifier.heightIn(min = HLHitTarget.minimum), verticalAlignment = Alignment.CenterVertically) {
            Button({ choosesMonth = !choosesMonth }, Modifier.semantics { onClick(chooseMonth, null) }) {
                Row(Modifier.heightIn(min = HLHitTarget.minimum), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                    Text(
                        LocaleFormats.current.date(month.atDay(1).atStartOfDay(utc).toInstant(), "yMMMM", locale, utc),
                        Modifier.padding(start = HLSpace.sm),
                        Font.hlHeadline,
                        if (choosesMonth) HLText.primary else SystemColor.label,
                    )
                    val turn = animateFloatAsState(if (choosesMonth) 90f else 0f, hlAnimation(swiftUISmooth()), label = "title")
                    Image("chevron.right", Modifier.graphicsLayer { rotationZ = turn.value }, Font.hlFootnote.weight(Font.Weight.semibold), HLText.primary)
                }
            }
            Spacer(Modifier.weight(1f))
            if (!choosesMonth) {
                MonthButton("chevron.left", stringResource(R.string.calendar_previous_month), pager.targetPage > 0) {
                    turning.launch { pager.animateScrollToPage(pager.targetPage - 1) }
                }
                MonthButton("chevron.right", stringResource(R.string.calendar_next_month), pager.targetPage < pager.pageCount - 1) {
                    turning.launch { pager.animateScrollToPage(pager.targetPage + 1) }
                }
            }
        }
        if (choosesMonth) {
            MonthWheels(month, first, last, locale) { pager.requestScrollToPage(page(it)) }
        } else {
            MonthPages(pager, first, firstDay, selected, earliest, latest, today, locale, onSelect)
        }
    }
}

@Composable
private fun MonthPages(
    pager: PagerState,
    first: YearMonth,
    firstDay: DayOfWeek,
    selected: LocalDate,
    earliest: LocalDate?,
    latest: LocalDate?,
    today: LocalDate,
    locale: Locale,
    onSelect: (LocalDate) -> Unit,
) {
    // A Sunday in UTC, for the names of the days.
    val names = remember(locale) {
        (0L until 7).map { LocaleFormats.current.date(LocalDate.of(2026, 1, 4).plusDays(firstDay.value % 7 + it).atStartOfDay(utc).toInstant(), "ccccc", locale, utc) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLEqualWidthRow(0.dp) {
            for (name in names) Text(name, Modifier.clearAndSetSemantics {}, Font.hlFootnote.weight(Font.Weight.semibold), SystemColor.tertiaryLabel, multilineTextAlignment = TextAlign.Center)
        }
        // The window keeps the height of the longest month, so no page moves the next one.
        HorizontalPager(pager, Modifier.fillMaxWidth().height(CELL * 6 + HLSpace.sm * 5), verticalAlignment = Alignment.Top) { page ->
            val shown = first.plusMonths(page.toLong())
            val leading = (shown.atDay(1).dayOfWeek.value - firstDay.value + 7) % 7
            val cells = List(leading) { null } + (1..shown.lengthOfMonth()).map { shown.atDay(it) }
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                for (week in cells.chunked(7)) {
                    HLEqualWidthRow(0.dp) {
                        for (day in week + List(7 - week.size) { null }) {
                            if (day == null) Box(Modifier.height(CELL)) else DayCell(day, day == selected, day == today, (earliest == null || day >= earliest) && (latest == null || day <= latest), locale) { onSelect(day) }
                        }
                    }
                }
            }
        }
    }
}

/** The month and the year on wheels, in the order the language writes them. Beyond the range the wheels go back to its edge. */
@Composable
fun MonthWheels(
    month: YearMonth,
    first: YearMonth,
    last: YearMonth,
    locale: Locale,
    /** What each wheel is called when it is read aloud. */
    monthName: String? = null,
    yearName: String? = null,
    identifier: String? = null,
    onChange: (YearMonth) -> Unit,
) {
    fun written(of: YearMonth, skeleton: String) = LocaleFormats.current.date(of.atDay(1).atStartOfDay(utc).toInstant(), skeleton, locale, utc)
    val months = remember(locale) { (1..12).map { written(YearMonth.of(2026, it), "LLLL") } }
    val years = remember(locale, first, last) { (first.year..last.year).map { written(YearMonth.of(it, 1), "y") } }
    val monthWheel = @Composable { Wheel(months, month.monthValue - 1, 140.dp, monthName, identifier?.let { "$it.month" }) { onChange(month.withMonth(it + 1).coerceIn(first, last)) } }
    val yearWheel = @Composable { Wheel(years, month.year - first.year, 100.dp, yearName, identifier?.let { "$it.year" }) { onChange(month.withYear(first.year + it).coerceIn(first, last)) } }
    Wheels(Modifier.fillMaxWidth()) {
        if (locale.language == "ko" || locale.language == "zh") {
            yearWheel()
            monthWheel()
        } else {
            monthWheel()
            yearWheel()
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
        SystemButtonStyle,
    ) {
        Box(Modifier.fillMaxWidth().height(CELL), contentAlignment = Alignment.Center) {
            Box(Modifier.size(CELL).background(if (isSelected) HLText.primary else Color.Transparent, Circle), contentAlignment = Alignment.Center) {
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
private fun MonthButton(symbol: String, label: String, enabled: Boolean, action: () -> Unit) = Button(action, Modifier.semantics { contentDescription = label }, enabled, SystemButtonStyle) {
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
    Wheels(Modifier.padding(horizontal = HLSpace.lg, vertical = HLSpace.sm)) {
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

/** Wheels side by side. One soft band runs behind the chosen row of all of them. */
@Composable
private fun Wheels(modifier: Modifier, wheels: @Composable () -> Unit) {
    val band = SystemColor.tertiarySystemFill
    val row = modifier.drawBehind {
        val height = ROW.toPx()
        drawRoundRect(band, Offset(0f, (size.height - height) / 2), Size(size.width, height), CornerRadius(HLRadius.sm.toPx()))
    }
    Row(row, horizontalArrangement = Arrangement.Center) { wheels() }
}

/**
 * One wheel: five rows, the chosen one in the middle, one tick
 * for each row that passes. It always comes to rest on the value that counts:
 * a time the form does not take rolls back.
 */
@Composable
private fun Wheel(values: List<String>, selected: Int, width: Dp = 72.dp, name: String? = null, identifier: String? = null, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val haptics = LocalHapticFeedback.current
    val select by rememberUpdatedState(onSelect)
    val shown by rememberUpdatedState(selected)
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > state.layoutInfo.visibleItemsInfo.firstOrNull()?.size.orZero() / 2) 1 else 0 }
            .distinctUntilChanged()
            .filter { state.isScrollInProgress }
            .collect { haptics.performHapticFeedback(HLHaptic.wheel) }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.filter { !it }.collect {
            if (state.firstVisibleItemIndex == shown) return@collect
            select(state.firstVisibleItemIndex.coerceIn(values.indices))
            // The answer to the choice is there with the frame after the next one.
            repeat(2) { withFrameNanos {} }
            if (state.firstVisibleItemIndex != shown) state.animateScrollToItem(shown)
        }
    }
    // Another wheel can move this one: at the edge of the range the minutes go with the hours.
    LaunchedEffect(selected) { if (!state.isScrollInProgress && state.firstVisibleItemIndex != selected) state.animateScrollToItem(selected) }
    val middle by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
    Box(Modifier.width(width).height(ROW * 5), contentAlignment = Alignment.Center) {
        LazyColumn(
            Modifier.fillMaxWidth().height(ROW * 5).clearAndSetSemantics {
                if (name != null) contentDescription = name
                if (identifier != null) testTag = identifier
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
                Box(Modifier.fillMaxWidth().height(ROW).clickable(remember { MutableInteractionSource() }, null) { select(index) }, contentAlignment = Alignment.Center) {
                    val distance = abs(index - middle)
                    Text(values[index], font = Font.system(23.dp).monospacedDigit(), foregroundStyle = SystemColor.label.opacity(1f - 0.3f * distance.coerceAtMost(2)))
                }
            }
        }
    }
}

private fun Int?.orZero(): Int = this ?: 0

private val ROW = 34.dp

/** One day of the calendar. */
private val CELL = 40.dp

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
