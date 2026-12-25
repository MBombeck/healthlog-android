package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.Section

/**
 * On, doses fall due with reminders and adherence. Off, the medication is kept
 * as a record: nothing falls due, reminds or counts. Offered only by a server
 * that knows the field.
 */
@Composable
fun MedicationTrackIntakeSection(isOn: Boolean, onChange: (Boolean) -> Unit) =
    Section(header = { HLSectionHeader(stringResource(R.string.med_edit_trackintake_section)) }) {
        // The line speaks only when the switch is off: tracking is the expected case, a record is the one to explain.
        HLSettingsToggleRow(
            title = stringResource(R.string.med_edit_trackintake_label),
            description = if (isOn) null else stringResource(R.string.med_edit_trackintake_helperoff),
            isOn = isOn,
            onChange = onChange,
            accessibilityID = "med.edit.trackIntake",
        )
    }

/**
 * What the editor knows of the tracking: the switch as shown, and the server's
 * own `trackIntake`. Null there means the server does not know the field; then
 * the switch is not offered and the field is never sent.
 */
data class MedicationTrackIntakeFormValue(val tracked: Boolean = true, val server: Boolean? = null)
