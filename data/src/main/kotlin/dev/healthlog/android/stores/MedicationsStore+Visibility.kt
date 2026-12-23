package dev.healthlog.android.stores

import dev.healthlog.android.models.Medication
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome

/** The two lists of the page. Reminders, badge and widgets read [activeMedications]: hiding must not reach them. */
fun MedicationsStore.visibleActiveMedications(hiding: Set<String>): List<Medication> = activeMedications.filter { it.id !in hiding }

fun MedicationsStore.hiddenActiveMedications(hiding: Set<String>): List<Medication> = activeMedications.filter { it.id in hiding }

/** Archived it stands under "Archived" and nowhere else. */
suspend fun MedicationsStore.archive(id: String, releasingFrom: MedicationVisibilityStore?): WriteOutcome {
    releasingFrom?.unhide(id)
    return archive(id)
}

suspend fun MedicationsStore.unarchive(id: String, releasingFrom: MedicationVisibilityStore?): WriteOutcome {
    releasingFrom?.unhide(id)
    return unarchive(id)
}

/** The order that is sent. A hidden medication keeps its place in it, and none is ever lost. */
object MedicationVisibilityOrder {
    fun merged(fullOrder: List<String>, visibleOrder: List<String>, hidden: Set<String>): List<String> {
        val queue = ArrayDeque((visibleOrder + fullOrder).filter { it !in hidden }.distinct())
        return fullOrder.mapNotNull { id -> if (id in hidden) id else queue.removeFirstOrNull() } + queue
    }
}
