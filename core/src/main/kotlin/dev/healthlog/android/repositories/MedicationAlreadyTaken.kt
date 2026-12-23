package dev.healthlog.android.repositories

import java.time.Instant

/**
 * The slot was taken before. Nothing was written and nothing is queued; the
 * answer carries the first dose. From `MedicationsRepository+ReminderIntake`,
 * whose other parts follow with the repository.
 */
data class MedicationAlreadyTaken(val takenAt: Instant?, val source: String?) : Exception()
