package dev.healthlog.android.screens.insights.bloodpressureweek

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.of
import dev.healthlog.android.models.unitSuffix
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId

/** The single readings of a blood pressure week, day by day in the order they were taken. */
@Composable
fun BloodPressureWeekReadingsPage(week: BloodPressureWeek, units: UnitPreferences, onBack: () -> Unit) =
    HLNavigationPage(onBack, Modifier.testTag("bpWeek.readingsPage"), title = localizedString("bpWeek.title")) {
        HLPage {
            BloodPressureWeekReadingsPage.days(week).forEach { day ->
                HLSectionHeader(BloodPressureWeekWording.weekday(day, abbreviated = false))
                HLCard(null, layout = HLCardLayout.rows) {
                    BloodPressureWeekReadingsPage.readings(day).forEach { reading ->
                        HLRow(
                            BloodPressureWeekReadingsPage.time(reading.at, week),
                            detail = BloodPressureWeekWording.reason(reading),
                            value = "${BloodPressureWeekWording.pair(reading.systolic, reading.diastolic, units)} ${units.bloodPressure.unitSuffix}",
                        )
                    }
                }
            }
        }
    }

object BloodPressureWeekReadingsPage {
    /** The days that hold a reading. */
    fun days(week: BloodPressureWeek): List<BloodPressureWeek.Day> = week.days.filter { readings(it).isNotEmpty() }

    fun readings(day: BloodPressureWeek.Day): List<BloodPressureWeek.Reading> = (day.morning.readings + day.evening.readings).sortedBy { it.at }

    /** In the week's own zone, where its mornings and evenings are. */
    fun time(date: Instant, week: BloodPressureWeek): String = HLTimeFormat.shortTime(
        date,
        locale = HLTimeFormat.current(UserDefaults.standard).formattingLocale,
        timeZone = tryOrNull { ZoneId.of(week.timeZone) } ?: HLClock.zone(),
    )
}
// inlined: value: the row above
