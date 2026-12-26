package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.Medication
import dev.healthlog.android.repositories.MedicationPhaseConfigProviding
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HLClock
import java.time.ZoneId

/** One or two sentences on when the reminders for this medication come, and "Adjust" for its phases. */
@Composable
fun MedicationReminderSettingsSection(
    medication: Medication,
    currentDose: ComplianceCurrentDose?,
    timeZone: ZoneId = HLClock.zone(),
    /** Null shows the sentence alone. */
    repository: MedicationPhaseConfigProviding? = null,
    /** The record in use lets the caller change medications. */
    canAdjust: Boolean = true,
) {
    val summary = MedicationReminderWords.summary(medication, currentDose) ?: return
    val model = repository?.takeIf { summary.offersPhaseConfig }?.let { rememberPageStore("phases") { MedicationPhaseConfigModel(medication.id, it) } }
    var isEditing by rememberSaveable { mutableStateOf(false) }
    if (model != null) {
        LaunchedEffect(medication.id) {
            if (model.state == MedicationPhaseConfigModel.LoadState.idle || model.state == MedicationPhaseConfigModel.LoadState.failed) model.load()
        }
    }
    HLCard(localizedString("med.reminders.title"), Modifier.testTag("med.reminders.section")) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            Text(MedicationReminderWords.text(summary, timeZone = timeZone), HLTextRole.prose, Modifier.fillMaxWidth().testTag("med.reminders.words"))
            if (model != null && canAdjust) {
                HLButton(
                    localizedString("med.reminders.adjust"), Modifier.testTag("med.reminders.adjust"), variant = HLButton.Variant.secondary, width = HLButton.Width.fitted,
                ) {
                    model.beginEditing()
                    isEditing = true
                }
            }
        }
    }
    if (model != null) Sheet(isEditing, { isEditing = false }) { MedicationReminderPhasesSheet(model) }
}
// inlined: loadPhases: the LaunchedEffect of the section
