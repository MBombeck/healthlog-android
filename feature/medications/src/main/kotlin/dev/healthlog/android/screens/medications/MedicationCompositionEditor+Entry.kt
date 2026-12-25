package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIngredient
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.stores.AppContainer

object MedicationCompositionEditLink {
    /** Only when the read carried `ingredients`, for a person who may change the medications, and for an empty one only where it makes sense. */
    fun isOffered(medication: Medication, lines: List<MedicationIngredient>, serverKnowsComposition: Boolean, access: AccountAccess?): Boolean =
        serverKnowsComposition && MedicationCompositionAccess.canEdit(access ?: AccountAccess.ownerOnly) &&
            (lines.isNotEmpty() || MedicationCompositionAccess.offersEmptyComposition(medication.category))

    fun offersLabelPhoto(container: AppContainer): Boolean {
        val gate = container.aiCapabilityGate
        return MedicationCompositionAccess.offersLabelPhoto(
            access = container.accountAccess ?: AccountAccess.ownerOnly,
            reportsCapabilities = gate.reportsCapabilities,
            capability = gate.state(AICapabilityKey.supplementLabel),
            usage = gate.account?.usage?.level,
        )
    }
}

/** The link under the composition, to correct it or to enter the first one. */
@Composable
fun MedicationCompositionEditLink(medication: Medication, lines: List<MedicationIngredient>, container: AppContainer, onSaved: suspend () -> Unit) {
    val path = LocalNavigationPath.current
    HLLinkButton(
        localizedString(if (lines.isEmpty()) "medications.composition.edit.add" else "medications.composition.edit.link"),
        Modifier.testTag("medications.composition.edit"),
    ) {
        val model = MedicationCompositionEditorModel(
            medication.id, lines, container.medicationIngredientsRepo, offReason = { container.moduleGate.offReason(ModuleKey.nutrients) },
        )
        val offersLabelPhoto = MedicationCompositionEditLink.offersLabelPhoto(container)
        path?.add(PushedPage { MedicationCompositionEditor(model, offersLabelPhoto, onSaved) })
    }
}

// inlined: access: AppContainer.accountAccess
