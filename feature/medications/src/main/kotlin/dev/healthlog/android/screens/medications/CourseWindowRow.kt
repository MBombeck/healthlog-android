package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId

/**
 * Course days are midnight UTC and nothing else: the pickers run in UTC, a pick
 * becomes the midnight of its day, and `MedicationCadenceLogic.courseDay` names
 * it. A device clock in between moved the day for everyone west of it.
 */
object CourseWindowRow {
    val anchorTimeZone: ZoneId = ProfileDay.utcCalendar.timeZone

    /** The day it is for the account, from which the server counts. */
    fun today(now: Instant = HLClock.now(), timeZone: ZoneId = ProfileDay.timeZone): Instant = ProfileDay.anchor(`for` = now, timeZone = timeZone)

    fun normalized(picked: Instant): Instant = ProfileDay.utcCalendar.startOfDay(picked)

    /** What the end becomes when "No end date" is switched. Off, it starts at the start. */
    fun endsOn(noEnd: Boolean, startsOn: Instant?): Instant? = if (noEnd) null else startsOn ?: today()

    fun isRangeValid(startsOn: Instant?, endsOn: Instant?): Boolean = startsOn == null || endsOn == null || endsOn >= startsOn
}

/**
 * The first and the last day of a course. For a single dose ([isOneShot], read
 * from the rhythm and never a switch of its own) the end stays on the start and
 * is not shown.
 */
@Composable
fun CourseWindowRow(
    startsOn: Instant?,
    onStartsOn: (Instant?) -> Unit,
    endsOn: Instant?,
    onEndsOn: (Instant?) -> Unit,
    isOneShot: Boolean,
) {
    DatePicker(
        // No start means "from now on". Touching the picker sets one.
        selection = startsOn ?: CourseWindowRow.today(),
        onChange = {
            val newStart = CourseWindowRow.normalized(it)
            onStartsOn(newStart)
            if (isOneShot) onEndsOn(newStart)
        },
        displayedComponents = setOf(DatePickerComponent.date),
        zone = CourseWindowRow.anchorTimeZone,
    ) { HLRowTitle(stringResource(R.string.med_schedule_course_startson)) }

    if (isOneShot) return
    Toggle(endsOn == null, { onEndsOn(CourseWindowRow.endsOn(noEnd = it, startsOn = startsOn)) }) {
        HLRowTitle(stringResource(R.string.med_schedule_course_noenddate))
    }
    if (endsOn == null) return
    DatePicker(
        selection = endsOn,
        onChange = { onEndsOn(CourseWindowRow.normalized(it)) },
        displayedComponents = setOf(DatePickerComponent.date),
        zone = CourseWindowRow.anchorTimeZone,
    ) { HLRowTitle(stringResource(R.string.med_schedule_course_endson)) }
    if (!CourseWindowRow.isRangeValid(startsOn, endsOn)) {
        HLFormErrorText(stringResource(R.string.med_schedule_course_invalidrange), font = Font.hlCaption)
    }
}
