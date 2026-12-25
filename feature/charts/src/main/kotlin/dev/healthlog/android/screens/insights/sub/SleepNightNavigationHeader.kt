package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLStepperHeader
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.screens.insights.SleepNightDay
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The night on screen between the one before and the one after it. */
@Composable
fun SleepNightNavigationHeader(displayedKey: String, latestDayKey: String?, isLoading: Boolean, onNavigate: (String) -> Unit) {
    fun target(days: Int) = SleepNightNavigationHeader.dayKey(displayedKey, shiftedBy = days)
    HLStepperHeader(
        SleepNightDay.label(displayedKey).orEmpty(),
        previousLabel = localizedString("sleep.nav.previous"),
        nextLabel = localizedString("sleep.nav.next"),
        canGoPrevious = !isLoading && SleepNightNavigationHeader.canNavigate(displayedKey, -1, latestDayKey),
        canGoNext = !isLoading && SleepNightNavigationHeader.canNavigate(displayedKey, 1, latestDayKey),
        previous = { target(-1)?.let(onNavigate) },
        next = { target(1)?.let(onNavigate) },
    )
}

object SleepNightNavigationHeader {
    /** Not past the latest night, and a year back at most. */
    fun canNavigate(displayedKey: String, by: Int, latestDayKey: String?, now: Instant = HLClock.now()): Boolean {
        val target = dayKey(displayedKey, shiftedBy = by) ?: return false
        if (by > 0) return target <= (latestDayKey ?: SleepNightRepository.dayKey(`for` = now))
        return target >= SleepNightRepository.utcDayKey(`for` = now.minus(365, ChronoUnit.DAYS))
    }

    fun dayKey(key: String, shiftedBy: Int): String? = if (SleepNightRepository.date(fromDayKey = key) == null) null else ProfileDay.key(key, addingDays = shiftedBy)
}
// inlined: navigate, utcCalendar: target above and ProfileDay
