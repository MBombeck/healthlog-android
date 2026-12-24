package dev.healthlog.android.stores

import dev.healthlog.android.repositories.MedicationPlanRows
import dev.healthlog.android.repositories.planRows
import dev.healthlog.android.repositories.replacePlan
import dev.healthlog.android.util.HLError

// **A plan with several rhythms, written as a whole.**
//
// The write replaces every row, so it is only made over the rows the person saw:
// they are read once more right before it, and a plan changed meanwhile (on the
// web, on another device) is not overwritten. It never stands in the queue.

suspend fun MedicationsStore.planRows(id: String): MedicationPlanRows {
    val sessionLease = captureAuthenticatedSessionLease() ?: throw HLError.Canceled
    return repo.planRows(id = id).also { sessionLease.requireCurrent() }
}

/** Writes [next] in place of [over] and answers with the rows as stored. Throws a conflict when the plan is no longer the one that was opened. */
suspend fun MedicationsStore.replacePlan(next: MedicationPlanRows, over: MedicationPlanRows): MedicationPlanRows {
    val sessionLease = captureAuthenticatedSessionLease() ?: throw HLError.Canceled
    val stored = repo.planRows(id = over.medicationID)
    sessionLease.requireCurrent()
    if (stored != over) throw HLError.WriteConflictUnresolved("medications.plan")
    val (medication, plan) = repo.replacePlan(next)
    sessionLease.requireCurrent()
    adoptUpdated(medication, sessionLease)
    // The server dropped the open doses of the old times that lie ahead. The list of today must not offer them on.
    swr?.invalidate(listOf(todayIntakesKey))
    sessionLease.requireCurrent()
    readTodayAfterDelete()
    return plan
}
