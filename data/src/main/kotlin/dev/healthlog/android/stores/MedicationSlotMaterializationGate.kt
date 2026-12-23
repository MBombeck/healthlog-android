package dev.healthlog.android.stores

import dev.healthlog.android.services.MedicationSlotMaterialization
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.util.UserDefaults

/** Whether the server lists every dose of today itself. Remembered, because the question comes before the answer. */
class MedicationSlotMaterializationGate(private val defaults: UserDefaults = UserDefaults.standard) {
    /** Null: never asked. */
    var serverMaterializesSlots: Boolean? = if (defaults.contains(defaultsKey)) defaults.bool(forKey = defaultsKey) else null
        private set

    /** Only when the server is known not to. */
    val synthesisEnabled: Boolean
        get() = serverMaterializesSlots == false

    fun apply(info: ServerVersionInfo) = record(MedicationSlotMaterialization.isAvailable(on = info))

    fun record(materializes: Boolean) {
        serverMaterializesSlots = materializes
        defaults.set(materializes, forKey = defaultsKey)
    }

    /** Another server: the answer was about the last one. */
    fun forget() {
        serverMaterializesSlots = null
        defaults.removeObject(forKey = defaultsKey)
    }

    companion object {
        internal const val defaultsKey = "hl.medications.serverMaterializesSlots"
    }
}
