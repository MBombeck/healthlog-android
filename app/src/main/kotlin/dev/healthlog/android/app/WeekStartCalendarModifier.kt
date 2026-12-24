package dev.healthlog.android.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.healthlog.android.designsystem.LocalCalendarFirstDay
import dev.healthlog.android.util.HLWeekStart
import java.time.DayOfWeek

object WeekStartCalendarModifier {
    /** Only a day the person has pinned; without one the device keeps its own. */
    fun firstDay(stored: HLWeekStart?): DayOfWeek? = stored?.takeIf { it.calendarWeekday != null }?.let { DayOfWeek.of(it.isoWeekday) }
}

/** The calendars of [content] begin their weeks with the day of the account. */
@Composable
fun WeekStartCalendarModifier(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalCalendarFirstDay provides WeekStartCalendarModifier.firstDay(HLWeekStart.stored(`in` = HLWeekStart.observed.value)),
    content = content,
)
// inlined: calendar: firstDay; `Calendar` here holds no first day
