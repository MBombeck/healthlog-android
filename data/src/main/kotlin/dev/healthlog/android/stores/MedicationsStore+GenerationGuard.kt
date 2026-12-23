package dev.healthlog.android.stores

import dev.healthlog.android.models.MedicationIntake

internal fun MedicationsStore.bumpMutationGeneration() {
    mutationGeneration += 1
}

internal val MedicationsStore.currentMutationGeneration: Long
    get() = mutationGeneration

internal fun MedicationsStore.applyTodayIntakes(value: List<MedicationIntake>, loadGeneration: Long): Boolean =
    applyTodayIntakes(value, loadGeneration, asOf = doseConfirmation.asOf, notify = true)
