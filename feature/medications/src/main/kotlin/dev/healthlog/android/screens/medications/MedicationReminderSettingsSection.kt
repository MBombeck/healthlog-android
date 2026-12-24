package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.Medication
import dev.healthlog.android.util.HLClock
import java.time.ZoneId

/** One or two sentences on when the reminders for this medication come. */
@Composable
fun MedicationReminderSettingsSection(medication: Medication, currentDose: ComplianceCurrentDose?, timeZone: ZoneId = HLClock.zone()) {
    val summary = MedicationReminderWords.summary(medication, currentDose) ?: return
    HLCard(localizedString("med.reminders.title"), Modifier.testTag("med.reminders.section")) {
        Text(MedicationReminderWords.text(summary, timeZone = timeZone), HLTextRole.prose, Modifier.fillMaxWidth().testTag("med.reminders.words"))
        // omitted: loadPhases, canAdjust, sheet, med_reminders_adjust, med.reminders.adjust: "Adjust" and what it reads come with the sheet of the reminder phases
    }
}
// omitted: MedicationReminderPhasesSheet, HLButton: adjusting the phases comes with the editor of the plan
// omitted: HLSpace.sm 0 of 1: above "Adjust", which comes with its sheet
