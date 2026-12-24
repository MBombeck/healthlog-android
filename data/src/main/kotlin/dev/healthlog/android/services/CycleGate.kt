package dev.healthlog.android.services

import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.cycle.CycleGateResolver
import dev.healthlog.android.stores.ModuleGate
import dev.healthlog.android.stores.SettingsStore

/** The one place that says whether this person is offered the cycle. */
class CycleGate(private val settings: SettingsStore, private val moduleGate: ModuleGate? = null) {
    /** The server's word wins. Only without one the profile decides. Read by pages, and always from what is true now. */
    val isCycleTrackingAvailable: Boolean
        get() = moduleGate?.modules?.get(ModuleKey.cycle.wireKey)
            ?: CycleGateResolver.isAvailable(CycleGateResolver.Input(profileGender = settings.profile?.gender))
}
// omitted: refresh, refreshAsync, recompute: the answer is read from its sources whenever it is asked for
// omitted: biologicalSexProvider, cachedBiologicalSex: Health Connect keeps no sex
// omitted: cycleTrackingOptIn: the switch lives on the server, whose `modules.cycle` already counts it in
