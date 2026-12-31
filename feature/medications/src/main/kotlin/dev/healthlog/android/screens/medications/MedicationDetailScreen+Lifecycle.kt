package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task

/** The menu in the bar of the page: edit, then pause, resume, end and start by the rule of [MedicationLifecycleAction]. */
@Composable
internal fun MedicationDetailScreenState.lifecycleMenu(): HLTabHeaderActions {
    val edit = HLControlWord.edit.text
    val offered = MedicationLifecycleAction.offered(store.medication).map { it to localizedString(it.titleKey) }
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "MedicationDetail.menu") {
            Button(edit, "pencil", identifier = "MedicationDetail.menu.edit") { editing = MedicationEditRequest(store.medication) }
            for ((action, title) in offered) {
                Button(title, action.icon, enabled = !isRunningLifecycle, identifier = "MedicationDetail.menu.${action.rawValue}") {
                    if (action.asksFirst) {
                        showEndConfirm = true
                    } else {
                        runLifecycle(action)
                    }
                }
            }
        },
    )
}

/** Through the store of the list, then the page shows what the server answered. A refusal stands in its banner. */
internal fun MedicationDetailScreenState.runLifecycle(action: MedicationLifecycleAction) {
    if (isRunningLifecycle) return
    isRunningLifecycle = true
    lifecycleError = null
    Task {
        try {
            when (val outcome = action.run(on = medicationsStore, medicationID = store.medication.id)) {
                is MedicationsStore.WriteOutcome.Success, is MedicationsStore.WriteOutcome.Queued -> reloadAfterWrite()
                is MedicationsStore.WriteOutcome.Failed -> lifecycleError = outcome.error
            }
        } finally {
            isRunningLifecycle = false
        }
    }
}

/** The list again, the medication in its place on this page, then the intakes and the adherence. */
internal suspend fun MedicationDetailScreenState.reloadAfterWrite() {
    refreshMedication()
    store.load()
}

/** The list again and the medication in its place on this page. */
internal suspend fun MedicationDetailScreenState.refreshMedication() {
    val medicationID = store.medication.id
    medicationsStore.load(force = true)
    medicationsStore.medications.firstOrNull { it.id == medicationID }?.let(store::updateMedication)
}

/** Null takes the minimum away. The refusal, or null when it is saved or waits for the connection. */
internal suspend fun MedicationDetailScreenState.saveMinimumStock(doses: Int?): HLError? {
    val patch = MedicationsRepository.MedicationPatch(minimumStockDoses = doses, clearsMinimumStock = doses == null)
    val outcome = medicationsStore.update(store.medication.id, patch)
    if (outcome is MedicationsStore.WriteOutcome.Failed) return outcome.error
    editsMinimumStock = false
    refreshMedication()
    return null
}
