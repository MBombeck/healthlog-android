package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.UserDefaults

/**
 * Which cards of the wellness scores the person hid on this phone. It governs
 * only those the server keeps no row for (strain, stress, fitness age, vascular
 * age, balance of the variability); the rings of the first page are chosen on the
 * server. Nothing is hidden at first.
 */
class WellnessCardVisibilityStore(private val defaults: UserDefaults = UserDefaults.standard) : LogoutClearable {
    var hiddenIDs: Set<String> by mutableStateOf(defaults.stringArray(forKey = storageKey).orEmpty().toSet())
        private set

    fun isHidden(id: String): Boolean = id in hiddenIDs

    fun setHidden(id: String, hidden: Boolean) {
        if (hidden == isHidden(id)) return
        hiddenIDs = if (hidden) hiddenIDs + id else hiddenIDs - id
        defaults.set(hiddenIDs.sorted(), forKey = storageKey)
    }

    fun hide(id: String) = setHidden(id, true)

    fun show(id: String) = setHidden(id, false)

    override fun clearOnLogout() {
        hiddenIDs = emptySet()
        defaults.removeObject(forKey = storageKey)
    }

    private companion object {
        const val storageKey = "hl.insights.hiddenWellnessCards"
    }
}

// inlined: persist: setHidden
