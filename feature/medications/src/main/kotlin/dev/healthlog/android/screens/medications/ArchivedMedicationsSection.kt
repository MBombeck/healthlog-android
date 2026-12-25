package dev.healthlog.android.screens.medications

import android.icu.text.RelativeDateTimeFormatter
import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.SyncActivityCopy
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.courseHasEnded
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale

object ArchivedMedicationsSection {
    /** "Archived 3 days ago" in the language of the app. */
    fun relativeArchiveLabel(`for`: Instant, relativeTo: Instant): String =
        localized("medications.archived.relative %@", SyncActivityCopy.relativeTime(`for`, relativeTo, RelativeDateTimeFormatter.Style.LONG, Locale.getDefault()))

    /** Inactive because its course has ended, whatever the switch says: it opens, a restore would only resume what is over. */
    fun endedCourseOnly(medication: Medication): Boolean = medication.courseHasEnded

    // omitted: archiveRelativeFormatter: the formatter of SyncActivityCopy does the same
}

/** The archived medications. The line under each name says when it was archived, or that its course has ended. */
@Composable
fun ArchivedMedicationsSection(
    medications: List<Medication>,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onUnarchive: (Medication) -> Unit,
    /** The page of an ended course is where a new one starts. */
    onOpen: (Medication) -> Unit,
) =
    CollapsedMedicationsSection(
        title = localizedString("medications.section.archived.title"),
        medications = medications,
        // iOS 1.7.0 asks for this text with a number and reads out the key; the catalogue has it with a text.
        countAccessibilityLabel = localizedString("medications.section.archived.count_a11y %@", "${medications.size}"),
        isExpanded = isExpanded,
        onExpandedChange = onExpandedChange,
        detail = { medication ->
            if (ArchivedMedicationsSection.endedCourseOnly(medication)) {
                MedicationCourseBadge.Ended.title
            } else {
                medication.archivedAt?.let { ArchivedMedicationsSection.relativeArchiveLabel(it, relativeTo = HLClock.now()) } ?: medication.shownDose
            }
        },
        action = { medication ->
            if (ArchivedMedicationsSection.endedCourseOnly(medication)) {
                CollapsedMedicationsSection.RowAction(
                    systemImage = "chevron.right",
                    accessibilityLabel = { localizedString("medications.archived.open_a11y %@", it.name) },
                    identifierPrefix = "medications.archived.open",
                    perform = onOpen,
                )
            } else {
                CollapsedMedicationsSection.RowAction(
                    systemImage = "arrow.uturn.backward.circle",
                    accessibilityLabel = { localizedString("Restore %@", it.name) },
                    identifierPrefix = "medications.archived.restore",
                    perform = onUnarchive,
                )
            }
        },
    )
