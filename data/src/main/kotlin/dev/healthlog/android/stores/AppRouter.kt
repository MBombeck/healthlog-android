package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList

/** Which tab is open, and what lies on top of it. */
class AppRouter {
    /** Swift: `AuthenticatedShell.TabIdentifier`. */
    enum class TabIdentifier { home, measure, meds, insights, more }

    var selectedTab by mutableStateOf(TabIdentifier.home)

    // `NavigationPath` in Swift. The shell gives each one to its own display.
    val homePath: SnapshotStateList<Any> = mutableStateListOf()
    val medsPath: SnapshotStateList<Any> = mutableStateListOf()
    val insightsPath: SnapshotStateList<Any> = mutableStateListOf()
    val morePath: SnapshotStateList<Any> = mutableStateListOf()

    fun openMedicationDetail(detail: MedicationDetailRoute) {
        selectedTab = TabIdentifier.meds
        medsPath.clear()
        medsPath += detail
    }
}

/** One medication, and where its page opens. */
data class MedicationDetailRoute(val id: String, val focus: Focus = Focus.overview) {
    enum class Focus {
        overview,

        /** Scrolls to the history. */
        history,

        /** Opens the history and stays on top. */
        compliance,
    }
}
