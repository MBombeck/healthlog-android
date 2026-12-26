package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.localizedString

/**
 * "No unit" beside the field of a lab unit. On, the field is hidden and the
 * value goes out as the unity "1"; off again, what was typed is back. Never
 * beside the dose of a medication.
 */
@Composable
fun LabNoUnitToggle(isOn: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    HLSettingsToggleRow(localizedString("labs.unit.none"), null, isOn, onChange, isEnabled = enabled, accessibilityID = "labs.unit.none")

// omitted: accessibilityHint, labs_unit_nonehint: TalkBack reads the name of the switch
// inlined: fieldBinding: the forms hide the field while the switch is on and keep what was typed
