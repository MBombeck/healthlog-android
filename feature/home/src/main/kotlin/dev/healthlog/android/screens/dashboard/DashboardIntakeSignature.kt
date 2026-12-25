package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.stores.MedicationsStore

/** How many doses of today are settled. A change of it is a dose somebody marked. */
data class DashboardIntakeSignature(val loaded: Boolean, val resolved: Int) {
    constructor(store: MedicationsStore) : this(
        loaded = store.hasLoadedMedications,
        resolved = store.todayIntakes.count { it.status == IntakeStatus.taken || it.status == IntakeStatus.skipped },
    )

    companion object {
        /** The first load is no answer of the person. */
        fun shouldRefreshSummary(from: DashboardIntakeSignature, to: DashboardIntakeSignature): Boolean = from.loaded && to.loaded && from.resolved != to.resolved
    }
}
