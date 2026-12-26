package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLNumberField
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MedicationPhaseConfig
import dev.healthlog.android.models.MedicationReminderPhase
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.Task

/**
 * The reminder phases of a medication with a plan. One card per phase in the
 * order a dose goes through them: due, still due, overdue, missed, each with
 * what it does, minutes or a share of the dose window, and its value. The check
 * mark saves all four; a refused save names the allowed range under the cards.
 */
@Composable
fun MedicationReminderPhasesSheet(model: MedicationPhaseConfigModel) = HLSheetScaffold(
    localizedString("med.phases.title"),
    action = HLSheetAction.save(isEnabled = model.canSave) { model.save() },
    isDirty = model.isDirty,
    isBusy = model.isSaving,
    confirmIdentifier = "med.phases.save",
) {
    HLPage {
        when (model.state) {
            MedicationPhaseConfigModel.LoadState.loaded -> Form(model)
            MedicationPhaseConfigModel.LoadState.failed -> FailedCard(model)
            MedicationPhaseConfigModel.LoadState.idle, MedicationPhaseConfigModel.LoadState.loading -> {
                Box(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), contentAlignment = Alignment.Center) { HLInlineProgress() }
                LaunchedEffect(Unit) { if (model.state == MedicationPhaseConfigModel.LoadState.idle) model.load() }
            }
        }
    }
}

@Composable
private fun Form(model: MedicationPhaseConfigModel) {
    Text(localizedString("med.phases.description"), HLTextRole.footnote, Modifier.fillMaxWidth())
    for (phase in MedicationReminderPhase.entries) MedicationReminderPhaseCard(phase, model)
    model.saveError?.let { HLFormErrorText(it, Modifier.fillMaxWidth().testTag("med.phases.error")) }
    HLButton(
        localizedString("med.phases.reset"), Modifier.testTag("med.phases.reset"), variant = HLButton.Variant.secondary, enabled = !model.isSaving,
    ) { model.resetToDefaults() }
}

@Composable
private fun FailedCard(model: MedicationPhaseConfigModel) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("med.phases.error.load"), HLTextRole.factLabel)
        HLButton(localizedString("med.phases.retry"), Modifier.testTag("med.phases.retry"), variant = HLButton.Variant.secondary) { Task { model.load() } }
    }
}

/** One phase: its name and what it does, the unit, the value. */
@Composable
private fun MedicationReminderPhaseCard(phase: MedicationReminderPhase, model: MedicationPhaseConfigModel) = HLCard {
    val mode = model.mode(phase)
    val range = MedicationPhaseConfig.valueRange
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Text(phase.title, HLTextRole.rowTitle, Modifier.semantics { heading() })
        Text(phase.hint, HLTextRole.footnote)
        HLAdaptiveSegmentedPicker(
            localizedString("med.phases.mode"),
            MedicationPhaseConfig.Mode.entries,
            mode,
            { model.setMode(it, phase) },
            label = {
                when (it) {
                    MedicationPhaseConfig.Mode.minutes -> localizedString("med.phases.mode.minutes")
                    MedicationPhaseConfig.Mode.percent -> localizedString("med.phases.mode.percent")
                }
            },
            modifier = Modifier.testTag("med.phases.${phase.rawValue}.mode"),
        )
        // "Reset" writes into the field as well, which keeps its own text while it is edited.
        HLNumberField(
            localizedString("med.phases.value"),
            model.value(phase),
            { model.setValue(it, phase) },
            unit = if (mode == MedicationPhaseConfig.Mode.minutes) HLUnit.Minutes else HLUnit.Percent,
            modifier = Modifier.testTag("med.phases.${phase.rawValue}.value"),
            range = range.first.toDouble()..range.last.toDouble(),
            fractionDigits = 0..0,
        )
    }
}
