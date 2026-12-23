package dev.healthlog.android.screens.medications

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.serverTakesHalves

/** The part of a tablet, or how many, one dose takes. The halves above one are offered by a server that takes them. */
@Composable
fun UnitsPerDosePicker(selection: MedicationUnitsPerDose, onSelect: (MedicationUnitsPerDose) -> Unit) {
    // A value outside the list (15, set on the web) gets a row of its own, so nothing snaps to one nobody chose.
    val curated = MedicationUnitsPerDose.pickerOptions(offeringHalves = MedicationUnitsPerDose.serverTakesHalves())
    val options = if (selection in curated) curated else curated + selection
    HLFormPicker(stringResource(R.string.med_form_unitsperdose_label), selection, onSelect, options, Modifier.testTag("med.form.unitsPerDose")) { it.label }
}

/** How many doses a pack holds: the title at the left, the number at the right. */
@Composable
fun MedicationDosesPerUnitField(text: String, onChange: (String) -> Unit) {
    val title = stringResource(R.string.med_form_dosesperunit_label)
    LabeledContent({ HLRowTitle(title) }) {
        TextField(
            prompt = stringResource(R.string.t_optional_59be),
            text = text,
            onChange = onChange,
            modifier = Modifier.semantics { contentDescription = title },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            multilineTextAlignment = TextAlign.End,
        )
    }
    // A number the server refuses keeps Save closed; this says why.
    if (!MedicationFormLogic.isDosesPerUnitTextValid(text)) HLFormErrorText(stringResource(R.string.med_form_dosesperunit_invalid))
}
