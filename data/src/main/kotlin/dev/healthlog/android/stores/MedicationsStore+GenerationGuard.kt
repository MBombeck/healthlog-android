package dev.healthlog.android.stores

import dev.healthlog.android.models.MedicationIntake

internal fun MedicationsStore.bumpMutationGeneration() {
    mutationGeneration += 1
}

/**
 * The request of an undo. A read that leaves before the server has it answers
 * with the dose as taken, and may be back during the undo or long after it: none
 * of them counts. So the caller reads today once more when the server has answered.
 */
internal suspend fun <Value> MedicationsStore.takingBack(send: suspend () -> Value): Value {
    val request = Any()
    contract.takingBack += request
    try {
        return send()
    } finally {
        // After a sign-out the list is that of another account.
        if (request in contract.takingBack) {
            contract.takingBack -= request
            bumpMutationGeneration()
        }
    }
}

internal val MedicationsStore.currentMutationGeneration: Long
    get() = mutationGeneration

internal fun MedicationsStore.applyTodayIntakes(value: List<MedicationIntake>, loadGeneration: Long): Boolean =
    applyTodayIntakes(value, loadGeneration, asOf = doseConfirmation.asOf, notify = true)
