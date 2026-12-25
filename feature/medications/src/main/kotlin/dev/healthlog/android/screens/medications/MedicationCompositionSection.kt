package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIngredient
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.compositionLines
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.expectsComposition
import dev.healthlog.android.screens.shared.RelatedRecordsModel
import dev.healthlog.android.stores.AppContainer

/**
 * What a medication contains, from its single read, which also carries what is
 * related: one read feeds both. A failed read shows itself only when the list
 * row says that a composition is stored, so a medication without one never
 * gains an error card.
 */
class MedicationCompositionModel {
    sealed interface State {
        data object Idle : State
        data class Loaded(val lines: List<MedicationIngredient>) : State
        data object Failed : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set

    /** The read carried `ingredients`, so the composition can be edited. An older server never gets the link. */
    var serverKnowsComposition by mutableStateOf(false)
        private set

    fun apply(medication: Medication) {
        serverKnowsComposition = medication.ingredients != null
        state = State.Loaded(medication.compositionLines.orEmpty())
    }

    fun apply(error: Exception) {
        state = when (RelatedRecordsModel.stateAfter(error)) {
            null -> return
            RelatedRecordsModel.State.Failed -> State.Failed
            else -> State.Loaded(emptyList())
        }
    }
}

@Composable
fun MedicationCompositionSection(
    model: MedicationCompositionModel,
    medication: Medication,
    container: AppContainer,
    /** Reads the medication again: the retry, and after a saved edit. */
    reload: suspend () -> Unit,
) {
    if (!container.moduleGate.isEnabled(ModuleKey.nutrients)) return
    when (val state = model.state) {
        MedicationCompositionModel.State.Idle -> Unit
        is MedicationCompositionModel.State.Loaded -> {
            val link = MedicationCompositionEditLink.isOffered(medication, state.lines, model.serverKnowsComposition, container.accountAccess)
            if (state.lines.isEmpty() && !link) return
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
                if (state.lines.isNotEmpty()) MedicationCompositionCard(state.lines)
                if (link) MedicationCompositionEditLink(medication, state.lines, container, reload)
            }
        }
        MedicationCompositionModel.State.Failed -> if (medication.expectsComposition) {
            HLCard {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                    HLCardLabel(localizedString("medications.composition.title"))
                    HLBlockFailure(
                        message = localizedString("medications.composition.loadFailed"), retryIdentifier = "medications.composition.retry", retry = reload,
                    )
                }
            }
        }
    }
}

/** The lines as delivered: the server's name and the amount per unit, with what was entered beside it when that was another unit. */
@Composable
fun MedicationCompositionCard(lines: List<MedicationIngredient>) =
    HLCard(localizedString("medications.composition.title"), Modifier.testTag("medications.composition")) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            HLFactGroup {
                for (line in lines) HLFactRow(line.displayName, line.amountText(), Modifier.testTag("medications.composition.row.${line.nutrient}"))
            }
            Text(localizedString("medications.composition.perUnitNote"), HLTextRole.rowSubtitle)
        }
    }
