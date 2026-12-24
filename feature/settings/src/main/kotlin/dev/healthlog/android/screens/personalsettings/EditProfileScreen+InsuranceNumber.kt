package dev.healthlog.android.screens.personalsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLFormList
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InsuranceNumberCountry
import dev.healthlog.android.screens.settings.rememberPush

/** The number of the insurance, after its country where the server knows countries. Each element is a row of the form. */
@Composable
internal fun InsuranceRows(state: EditProfileState) {
    if (!state.offersInsuranceCountry) {
        IdentifierRow(state, localizedString("Insurance number"), state.form.insuranceNumber, "editProfile.insuranceNumber", "insuranceNumber", KeyboardCapitalization.Characters) { typed ->
            state.edit { it.copy(insuranceNumber = typed) }
        }
        return
    }
    val country = state.form.insuranceCountry
    CountryRow(state)
    IdentifierRow(
        state, localizedString(EditProfileState.numberLabel(`for` = country)), state.form.insuranceNumber, "editProfile.insuranceNumber", "insuranceNumber",
        if (EditProfileState.capitalizes(country, offersCountry = true)) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
    ) { typed -> state.edit { it.copy(insuranceNumber = typed) } }
    if (InsuranceNumberCountry.hasGroupNumber(country)) {
        IdentifierRow(
            state, localizedString("editProfile.insurance.groupNumber"), state.form.insuranceGroupNumber, "editProfile.insuranceGroupNumber", "insuranceGroupNumber",
            KeyboardCapitalization.None,
        ) { typed -> state.edit { it.copy(insuranceGroupNumber = typed) } }
    }
}

@Composable
private fun CountryRow(state: EditProfileState) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    val push = rememberPush()
    val title = localizedString("editProfile.insurance.country")
    val options = EditProfileState.countryOptions()
    HLSettingsActionRow(
        title, HLSettingsActionRow.Presents.push, Modifier.testTag("editProfile.insuranceCountry"),
        trailing = { HLSettingsRowValueText(options.firstOrNull { it.code == state.form.insuranceCountry }?.name ?: state.form.insuranceCountry) },
    ) {
        push(title) {
            val dismiss = LocalDismiss.current
            HLFormList(options, { it.code }) { option ->
                HLChoiceRow(option.name, isSelected = option.code == state.form.insuranceCountry) {
                    state.edit { it.copy(insuranceCountry = option.code) }
                    dismiss()
                }
            }
        }
    }
    RejectionText(state.settings, "insuranceNumberCountry")
}

@Composable
private fun IdentifierRow(
    state: EditProfileState, label: String, text: String, identifier: String, path: String, capitalization: KeyboardCapitalization, onChange: (String) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    StackingRow({ HLRowTitle(label) }) { ProfileField(label, localizedString("Optional"), text, identifier, KeyboardType.Text, capitalization, autofill = null, onChange) }
    RejectionText(state.settings, path)
}

/** The field beside its label, or under it once what is typed no longer fits there. One field for both places, so it keeps the keyboard. */
@Composable
private fun StackingRow(label: @Composable () -> Unit, field: @Composable () -> Unit) = Layout(
    { label(); field() }, Modifier.fillMaxWidth(),
) { (label, field), constraints ->
    val gap = HLSpace.sm.roundToPx()
    val title = label.measure(Constraints(maxWidth = constraints.maxWidth))
    val room = constraints.maxWidth - title.width - gap
    val ideal = field.maxIntrinsicWidth(Constraints.Infinity)
    if (ideal <= room) {
        val placed = field.measure(Constraints.fixedWidth(room))
        val height = maxOf(title.height, placed.height)
        layout(constraints.maxWidth, height) {
            title.placeRelative(0, (height - title.height) / 2)
            placed.placeRelative(title.width + gap, (height - placed.height) / 2)
        }
    } else {
        val placed = field.measure(Constraints.fixedWidth(minOf(ideal, constraints.maxWidth)))
        val below = title.height + HLSpace.xxs.roundToPx()
        layout(constraints.maxWidth, below + placed.height) {
            title.placeRelative(0, 0)
            placed.placeRelative(0, below)
        }
    }
}

// inlined: insuranceCountryRow, insuranceNumberRow, insuranceGroupNumberRow, stackingRow, Picker: the parts above
// inlined: offersInsuranceCountry, insuranceValidationError, applyInsuranceDiff, insuranceDiff, isInsurancePath, showsRejectionAtField, capitalizes, numberLabel, countryOptions, InsuranceCountryOptionsCache, rejectionText, HLFormErrorText, hlText, editProfile.rejection.: EditProfileState.kt and EditProfileScreen.kt
// inlined: HLSpace.xs 2 of 3, role rowSubtitle 0 of 1: IdentifierRow is the row of both numbers, and RejectionText takes the font of the role
