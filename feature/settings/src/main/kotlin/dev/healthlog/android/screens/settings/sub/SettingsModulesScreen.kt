package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CyclePurgeState
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.stores.ModuleGate
import dev.healthlog.android.util.Task

/** Which parts of the app are on for this account. A part the operator or the server switched off says so instead of offering a switch. */
@Composable
fun SettingsModulesScreen(container: AppContainer, onBack: () -> Unit) {
    val gate = container.moduleGate
    var inFlight by remember { mutableStateOf(emptySet<ModuleKey>()) }
    var showError by remember { mutableStateOf(false) }
    HLNavigationPage(onBack, title = localizedString("Modules")) {
        HLPage {
            HLCard(localizedString("Optional features"), subtitle = localizedString("Weight, blood pressure and pulse are always available.")) {
                for (module in SettingsModulesScreen.offeredKeys(modules = gate.modules)) {
                    key(module) {
                        ModuleToggleRow(gate, module, isBusy = module in inFlight) { newValue ->
                            if (module in inFlight) return@ModuleToggleRow
                            inFlight = inFlight + module
                            Task {
                                val ok = gate.setEnabled(module, enabled = newValue)
                                inFlight = inFlight - module
                                if (!ok) showError = true
                            }
                        }
                    }
                }
            }
            CyclePurgeCard(container.cycleStore)
        }
    }
    HlAcknowledgeAlert(localizedString("Could not update modules. Please try again."), showError, { showError = false })
}

/** On iOS it stands beside the switch of the cycle and goes with it. Here it stays: what was noted before the tracking was switched off is still on the server. */
@Composable
private fun CyclePurgeCard(store: CycleStore) = HLCard {
    LaunchedEffect(store) { store.showPurge() }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLDeleteButton(
            HLDeleteButton.Form.row,
            HLDeleteAction.confirmed(localizedString("settings.cycle.purge.confirm.title"), localizedString("settings.cycle.purge.confirm.message")) { store.purgeAll() },
            Modifier.testTag("settings.cycle.purge"), title = localizedString("settings.cycle.purge.title"), enabled = store.purgeState != CyclePurgeState.Running,
        )
        when (val state = store.purgeState) {
            CyclePurgeState.Idle -> Unit
            CyclePurgeState.Running -> CenteredProgress(controlSize = ControlSize.small)
            CyclePurgeState.Done ->
                Label(localizedString("settings.cycle.purge.done"), "checkmark.circle.fill", Modifier.testTag("settings.cycle.purge.done"), Font.hlFootnote, HLColor.statusOK)
            // Without an answer the sentence below says what is known.
            is CyclePurgeState.Failed -> if (!store.isPurgeUnsettled) {
                Label(state.text, "exclamationmark.triangle.fill", Modifier.testTag("settings.cycle.purge.failed"), Font.hlFootnote, HLColor.statusBad)
            }
        }
        if (store.isPurgeUnsettled && store.purgeState != CyclePurgeState.Running) {
            Label(
                localizedString("settings.cycle.purge.unsettled"), "exclamationmark.triangle.fill", Modifier.testTag("settings.cycle.purge.unsettled"),
                Font.hlFootnote, HLColor.statusBad,
            )
            HLButton(localizedString("settings.cycle.purge.keep"), Modifier.testTag("settings.cycle.purge.keep"), variant = HLButton.Variant.secondary) {
                Task { store.keepWaitingEntries() }
            }
        }
    }
}

@Composable
private fun ModuleToggleRow(gate: ModuleGate, key: ModuleKey, isBusy: Boolean, onChange: (Boolean) -> Unit) {
    val row = SettingsModulesScreen.rowPresentation(`for` = gate.reconciledAccessState(key))
    HLSettingsToggleRow(
        localizedString(key.displayTitle), row.reason ?: key.displaySubtitle?.let { localizedString(it) }, gate.isEnabled(key), onChange,
        isBusy = isBusy, isEnabled = !isBusy && row.isSwitchOffered, accessibilityID = "settings.modules.toggle.${key.rawValue}",
    )
}

object SettingsModulesScreen {
    /** [reason] is the sentence itself, `ModuleAccessState` words it. */
    data class RowPresentation(val reason: String?, val isSwitchOffered: Boolean)

    val offeredKeys: List<ModuleKey> = ModuleKey.entries.filter { it.isUserToggleable && it !in ModuleKey.withoutAppSurface }

    fun offeredKeys(modules: Map<String, Boolean>?): List<ModuleKey> =
        offeredKeys.filter { it !in ModuleKey.offeredOnlyWhenNamed || modules?.get(it.wireKey) != null }

    fun rowPresentation(`for`: ModuleAccessState?): RowPresentation =
        if (`for` == null || `for`.offersSwitch) RowPresentation(reason = null, isSwitchOffered = true) else RowPresentation(`for`.offReason, isSwitchOffered = false)
}

/** A key of the catalogue. */
val ModuleKey.displayTitle: String
    get() = when (this) {
        ModuleKey.cycle -> "Cycle tracking"
        ModuleKey.mood -> "Mood"
        ModuleKey.sleep -> "Sleep"
        ModuleKey.glucose -> "Blood glucose"
        ModuleKey.workouts -> "Workouts"
        ModuleKey.recovery -> "Recovery"
        ModuleKey.labs -> "labs.list.title"
        ModuleKey.achievements -> "Achievements"
        ModuleKey.coach -> "AI coach"
        ModuleKey.insights -> "Insights overview"
        ModuleKey.doctorReport -> "Doctor report"
        ModuleKey.illness -> "illness.journal.title"
        ModuleKey.inboundDocuments -> "Documents"
        ModuleKey.nutrients -> "Nutrients"
        ModuleKey.medications -> "Medications"
        ModuleKey.environment -> "environment.list.title"
        ModuleKey.mentalHealth -> "more.mentalWellbeing.title"
        ModuleKey.mcp -> "MCP connector"
        ModuleKey.vaccinations -> "settings.modules.vaccinations.title"
        ModuleKey.timeline -> "settings.modules.timeline.title"
        ModuleKey.seizures -> "settings.modules.seizures.title"
        ModuleKey.imaging -> "imaging.title"
    }

/** Only where the title does not say it all. */
val ModuleKey.displaySubtitle: String?
    get() = when (this) {
        ModuleKey.cycle, ModuleKey.mood, ModuleKey.sleep, ModuleKey.glucose, ModuleKey.workouts, ModuleKey.labs, ModuleKey.achievements,
        ModuleKey.illness, ModuleKey.medications,
        -> null
        ModuleKey.recovery -> "Strain, training load and autonomic charge."
        ModuleKey.coach -> "On-device and AI coaching."
        ModuleKey.insights -> "AI summaries and wellness scores."
        ModuleKey.doctorReport -> "PDF report and FHIR export for your doctor."
        ModuleKey.inboundDocuments -> "Store doctor's letters, lab reports and scans — encrypted and searchable."
        ModuleKey.nutrients -> "Vitamins, minerals, water and caffeine from Apple Health."
        ModuleKey.environment -> "Weather and daylight context for your readings."
        ModuleKey.mentalHealth -> "WHO-5, PHQ-9 and GAD-7 check-ins."
        ModuleKey.mcp -> "settings.modules.mcp.subtitle"
        ModuleKey.vaccinations -> "settings.modules.vaccinations.subtitle"
        ModuleKey.timeline -> "settings.modules.timeline.subtitle"
        ModuleKey.seizures -> "settings.modules.seizures.subtitle"
        ModuleKey.imaging -> "settings.modules.imaging.subtitle"
    }

// inlined: toggleableCard, moduleToggleRow, toggle: the parts above
// omitted: requestNutrientAuthorizationIfNeeded, triggerNutrientSync: the rights for nutrients belong to Health Connect and come with the sync
// inlined: reasonKey: `reason`, the sentence itself
