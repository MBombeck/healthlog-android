package dev.healthlog.android.stores

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.carryingCategoryLabel

/** The server knows no moment of archiving. An answer must not lose the one noted here. */
internal fun MedicationsStore.preservingLocalArchivedAt(incoming: List<Medication>): List<Medication> {
    val localTimestamps = medications.mapNotNull { medication -> medication.archivedAt?.let { medication.id to it } }.toMap()
    if (localTimestamps.isEmpty()) return incoming
    return incoming.map { row ->
        val preserved = localTimestamps[row.id]
        if (row.active || row.archivedAt != null || preserved == null) return@map row
        Medication(
            id = row.id,
            name = row.name,
            dose = row.dose,
            treatmentClass = row.treatmentClass,
            category = row.category,
            dosesPerUnit = row.dosesPerUnit,
            schedule = row.schedule,
            lastTakenAt = row.lastTakenAt,
            todayEventCount = row.todayEventCount,
            notificationsEnabled = row.notificationsEnabled,
            active = row.active,
            archivedAt = preserved,
            trackIntake = row.trackIntake,
            recordedSchedule = row.recordedSchedule,
        ).carryingCategoryLabel(row.categoryLabel)
    }
}
