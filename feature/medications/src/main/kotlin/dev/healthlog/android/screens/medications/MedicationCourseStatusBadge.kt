package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationCourseStatus
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneOffset

/** Why Taken and Skipped are missing: the course has ended or not begun. From the server's `courseStatus` alone. */
sealed interface MedicationCourseBadge {
    data object Ended : MedicationCourseBadge
    data class StartsOn(val date: Instant) : MedicationCourseBadge

    /** The start is a calendar day kept as midnight UTC, so it is written in UTC. */
    val title: String
        get() = when (this) {
            Ended -> localized("medications.course.ended.badge")
            is StartsOn -> localized("medications.course.upcoming.badge %@", HLDateFormat.auto.formatDate(date, HLDateFormat.Style.abbreviated, ZoneOffset.UTC))
        }

    companion object {
        fun resolve(medication: Medication): MedicationCourseBadge? = when (medication.courseStatus) {
            MedicationCourseStatus.ended -> Ended
            MedicationCourseStatus.upcoming -> medication.startsOn?.let(::StartsOn)
            MedicationCourseStatus.current, MedicationCourseStatus.unknown, null -> null
        }
    }
}

@Composable
fun MedicationCourseStatusBadge(badge: MedicationCourseBadge) =
    HLBadge(badge.title, Modifier.testTag("medications.course.badge"), icon = if (badge == MedicationCourseBadge.Ended) "flag.checkered" else "calendar")
