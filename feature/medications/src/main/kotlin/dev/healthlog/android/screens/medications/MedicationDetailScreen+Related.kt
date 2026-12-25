package dev.healthlog.android.screens.medications

import dev.healthlog.android.repositories.medication
import kotlinx.coroutines.CancellationException

/** What is related stands only in the read of the one medication, not in the rows of the list. */
internal suspend fun MedicationDetailScreenState.loadRelated() {
    val repo = container.medicationsRepo
    val id = store.medication.id
    related.load {
        try {
            repo.medication(id).also(composition::apply).related?.items
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            composition.apply(error)
            throw error
        }
    }
}
