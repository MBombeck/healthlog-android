package dev.healthlog.android.screens.personalsettings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLMotion
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.AppLanguage

/** What a report to a doctor carries in its head. */
@Composable
internal fun PatientIdentitySection(state: EditProfileState) = Section(
    header = { HLSectionHeader(localizedString("Patient identity")) },
    footer = {
        val error = state.identityValidationError
        if (error != null) HLFormErrorText(error) else Text(localizedString("editProfile.identity.footer"))
    },
) {
    val optional = localizedString("Optional")
    FieldRow(localizedString("Full name"), optional, state.form.fullName, "editProfile.fullName", autofill = ContentType.PersonFullName) { typed ->
        state.edit { it.copy(fullName = typed) }
    }
    FieldRow(localizedString("Health insurer"), optional, state.form.insurerName, "editProfile.insurerName") { typed -> state.edit { it.copy(insurerName = typed) } }
    InsuranceRows(state)
    if (EditProfileState.showsInsurerIK(appLanguage = AppLanguage.current.rawValue)) {
        FieldRow(localizedString("Insurer ID (IK)"), optional, state.form.insurerIkNumber, "editProfile.insurerIkNumber", KeyboardType.Number) { typed ->
            state.edit { it.copy(insurerIkNumber = typed) }
        }
    }
}

/** The only sign that something was kept: there is no save button. */
@Composable
internal fun SavedCue(state: EditProfileState) {
    if (state.isSaving) {
        ProgressView(Modifier.testTag("editProfile.saveProgress"), ControlSize.small)
        return
    }
    val fade = hlAnimation(HLMotion.smooth<Float>())
    AnimatedVisibility(state.showSavedCue, enter = fadeIn(fade), exit = fadeOut(fade)) {
        HLBadge(localizedString("Saved"), Modifier.testTag("editProfile.savedCue"), icon = "checkmark.circle.fill", tone = HLBadge.Tone.success, form = HLBadge.Form.text)
    }
}

// inlined: insurerIKRow, LabeledContent, HLRowTitle: FieldRow
// inlined: applyIdentityDiff, applyIdentityBaseline, identityValidationError: EditProfileState.kt
