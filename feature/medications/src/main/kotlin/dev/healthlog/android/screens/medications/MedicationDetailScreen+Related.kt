package dev.healthlog.android.screens.medications

import dev.healthlog.android.repositories.medication

/** What is related stands only in the read of the one medication, not in the rows of the list. */
internal suspend fun MedicationDetailScreenState.loadRelated() {
    val repo = container.medicationsRepo
    val id = store.medication.id
    // omitted: composition: the ingredients of the same answer come with the package that shows them
    related.load { repo.medication(id).related?.items }
}
