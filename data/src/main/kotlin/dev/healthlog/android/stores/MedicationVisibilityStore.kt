package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.Medication
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The medications this device leaves out of its list. They stay active, and everything else goes on. */
class MedicationVisibilityStore(
    private val defaults: UserDefaults = UserDefaults.standard,
    private val ownerIDProvider: () -> String?,
) : LogoutClearable {
    /** Kept: a deleted account has no id any more when its selection is wiped. */
    private var ownerToken: String? = null

    /** The selection stands in the defaults; pages watch this. */
    private var revision by mutableStateOf(0)

    val hiddenIDs: Set<String>
        get() {
            revision
            return currentKey()?.let { defaults.stringArray(forKey = it) }.orEmpty().toSet()
        }

    fun isHidden(id: String): Boolean = id in hiddenIDs
    fun hide(id: String) = update { it + id }
    fun unhide(id: String) = update { it - id }

    fun hide(medication: Medication, undo: UndoCoordinator?) {
        hide(medication.id)
        undo?.enqueue(message = localized("medications.hidden.undo %@", medication.name)) { unhide(medication.id) }
    }

    /** Without an account every selection goes: nobody could reach a stale one. */
    fun wipeSelection() {
        val key = currentKey()
        if (key != null) {
            defaults.removeObject(forKey = key)
        } else {
            defaults.keys.filter { it.startsWith(keyPrefix) }.forEach { defaults.removeObject(forKey = it) }
        }
        revision += 1
    }

    private fun update(change: (Set<String>) -> Set<String>) {
        val key = currentKey() ?: return
        val before = defaults.stringArray(forKey = key).orEmpty().toSet()
        val ids = change(before)
        if (ids == before) return
        if (ids.isEmpty()) defaults.removeObject(forKey = key) else defaults.set(ids.sorted(), forKey = key)
        revision += 1
    }

    private fun currentKey(): String? {
        if (ownerToken == null) {
            ownerToken = ownerIDProvider()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }?.let(::partitionToken)
        }
        return ownerToken?.let { keyPrefix + it }
    }

    /** The selection stays, under the account's own key and without a name in it. */
    override fun clearOnLogout() {
        ownerToken = null
        revision += 1
    }

    companion object {
        internal const val keyPrefix = "hl.medications.hiddenIDs."

        /** Swift: `MeasurementsStore.backfillPartitionToken`. */
        private fun partitionToken(`for`: String): String =
            `for`.filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '_' || it == '-' }.ifEmpty { "_anonymous" }
    }
}
