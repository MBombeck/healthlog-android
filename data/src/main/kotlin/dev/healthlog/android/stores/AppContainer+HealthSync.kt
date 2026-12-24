package dev.healthlog.android.stores

import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.services.HealthSync

/** `:platform` hands in Health Connect before anything is loaded. */
fun AppContainer.connectHealthSync(sync: HealthSync) {
    healthSync = sync
}

/** Swift: `HealthKitAvailabilityPolicy.onboardingIncludesHealthKitStep`. There it is the iPad that goes without, here a phone that cannot run Health Connect. */
val AppContainer.onboardingIncludesHealthKitStep: Boolean
    get() = healthSync?.let { it.readiness() != HealthSync.Readiness.unsupported } ?: false

/** Swift: `hkReadinessStore.hasEverRequestedAuthorization`. */
val AppContainer.hasEverRequestedHealthData: Boolean
    get() = HKReadiness.hasEverRequestedAuthorization(ownerIDProvider(), defaults)

/** The cycle is asked for only where the account keeps one, and never on a guess. */
suspend fun AppContainer.syncsCycle(): Boolean {
    if (moduleGate.modules == null) moduleGate.load()
    return moduleGate.modules?.get(ModuleKey.cycle.wireKey) == true
}

/** Swift: `hkReadinessStore.requestAuthorization`, with the start of the first import. For whoever is signed in. */
suspend fun AppContainer.requestHealthData(phone: HealthAccessPhone, window: HealthKitBackfillWindow): HealthAccessRequest.Answer {
    val sync = healthSync ?: return HealthAccessRequest.Answer.failed
    val ownerID = ownerIDProvider() ?: return HealthAccessRequest.Answer.failed
    return HealthAccessRequest(sync, phone, defaults).run(ownerID = ownerID, window = window, includingCycle = syncsCycle())
}

/** The start chosen before, for a connection that is made anew. */
val AppContainer.healthBackfillWindow: HealthKitBackfillWindow
    get() = HealthKitBackfillWindowStorage.load(ownerIDProvider(), defaults) ?: HealthKitBackfillWindow.default

/** Whether this phone has its own key to the server already. */
suspend fun AppContainer.isHealthSyncConnected(): Boolean = healthSync?.isConnected(ownerIDProvider()) ?: false

/** The app came to the front. Health data is read for whoever is signed in, and for nobody before that. */
suspend fun AppContainer.healthSyncAppOpened() {
    if (authStore.phase is AuthStore.Phase.Authenticated) healthSync?.appOpened()
}
