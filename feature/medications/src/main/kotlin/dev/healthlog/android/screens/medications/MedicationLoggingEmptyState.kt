package dev.healthlog.android.screens.medications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.util.Task

/** Why there is nothing to log: the list is not there yet, there is no medication, or nothing is due. */
enum class MedicationLoggingEmptyState {
    loading,
    noMedications,
    nothingDue,
    ;

    enum class PrimaryAction { addMedication }

    data class Descriptor(val icon: String, val titleKey: String, val primaryAction: PrimaryAction?, val offersManualLog: Boolean)

    /** Null while nothing can be claimed. */
    fun presentationDescriptor(): Descriptor? = when (this) {
        loading -> null
        noMedications -> Descriptor("pills", "No medications yet", PrimaryAction.addMedication, offersManualLog = false)
        nothingDue -> Descriptor("checkmark.seal", "meds.quick.empty.title", primaryAction = null, offersManualLog = true)
    }

    companion object {
        fun resolve(hasLoadedMedications: Boolean, hasActiveMedications: Boolean): MedicationLoggingEmptyState = when {
            !hasLoadedMedications -> loading
            hasActiveMedications -> nothingDue
            else -> noMedications
        }
    }
}

@Composable
fun MedicationLoggingEmptyStateView(
    state: MedicationLoggingEmptyState,
    store: MedicationsStore,
    /** Null: the button that logs by hand is not there. */
    onLogManually: (() -> Unit)? = null,
) {
    var isPresentingAdd by remember { mutableStateOf(false) }
    HlErrorBannerOverlay(store.error, retry = { Task { store.load(force = true) } }) {
        // A list that did not come leaves the spinner up; the banner names the failure and tries again.
        Box(Modifier.fillMaxWidth().background(HLColor.background), contentAlignment = Alignment.Center) {
            val descriptor = state.presentationDescriptor()
            if (descriptor == null) {
                HLInlineProgress()
            } else {
                HLEmptyState(
                    icon = descriptor.icon,
                    title = localizedString(descriptor.titleKey),
                    modifier = Modifier.padding(horizontal = HLLayout.cardInset),
                    actions = when {
                        descriptor.primaryAction == MedicationLoggingEmptyState.PrimaryAction.addMedication -> {
                            {
                                HLButton(
                                    localizedString("Add medication"),
                                    Modifier.testTag("meds.empty.addMedication"),
                                    systemImage = "plus",
                                    variant = HLButton.Variant.secondary,
                                    action = { isPresentingAdd = true },
                                )
                            }
                        }
                        descriptor.offersManualLog && onLogManually != null -> {
                            {
                                HLButton(
                                    localizedString("med.dose.form.title"),
                                    Modifier.testTag("meds.quick.freelog"),
                                    systemImage = "square.and.pencil",
                                    variant = HLButton.Variant.secondary,
                                    action = onLogManually,
                                )
                            }
                        }
                        else -> null
                    },
                )
            }
        }
    }
    Sheet(isPresentingAdd, { isPresentingAdd = false }) {
        AddMedicationSheet(
            onSaved = {
                isPresentingAdd = false
                // With today's doses of the new one, so what is behind the sheet says what is due now.
                Task { store.load(force = true) }
            },
            store = store,
        )
    }
}
