package dev.healthlog.android.stores

import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.KnownServerVersion
import java.time.Instant

/** `:platform` hands in Health Connect before anything is loaded. */
fun AppContainer.connectHealthSync(sync: HealthSync) {
    healthSync = sync
}

/** Swift: `HealthKitAvailabilityPolicy.onboardingIncludesHealthKitStep`. There it is the iPad that goes without, here a phone that cannot run Health Connect, and a server that says it takes nothing from one or has no link a phone could tap: there the way would lead nowhere. */
val AppContainer.onboardingIncludesHealthKitStep: Boolean
    get() {
        val sync = healthSync ?: return false
        val serverRefuses = defaults.string(forKey = KnownServerVersion.defaultsKey) != null &&
            !(KnownServerVersion.hasCapability(HealthSync.serverFeature, defaults) && KnownServerVersion.hasCapability(HealthSync.connectFeature, defaults))
        return !serverRefuses && sync.readiness() != HealthSync.Readiness.unsupported
    }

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
    return HealthAccessRequest(sync, phone, defaults)
        .run(ownerID = ownerID, window = window, includingCycle = syncsCycle(), isCurrent = { ownerIDProvider() == ownerID })
}

/** Swift: `hkReadinessStore.state == .denied`. The phone is known to the server, was asked, and Health Connect gives nothing. */
fun AppContainer.hasDeclinedHealthData(progress: HealthSyncProgress): Boolean = progress.isPaired && !progress.isConnected && hasEverRequestedHealthData

/** The start chosen before, for a connection that is made anew. */
val AppContainer.healthBackfillWindow: HealthKitBackfillWindow
    get() = HealthKitBackfillWindowStorage.load(ownerIDProvider(), defaults) ?: HealthKitBackfillWindow.default

/** Whether this phone has its own key to the server already. */
suspend fun AppContainer.isHealthSyncConnected(): Boolean = healthSync?.isConnected(ownerIDProvider()) ?: false

/** Swift: `hkReadinessStore.shouldShowDashboardBanner`. */
fun AppContainer.showsHealthConnectBanner(isConnected: Boolean, now: Instant = HLClock.now()): Boolean {
    val sync = healthSync ?: return false
    if (!onboardingIncludesHealthKitStep) return false
    return HKReadiness.shouldShowDashboardBanner(ownerIDProvider(), isConnected = isConnected, handsOver = sync.isSyncAppInstalled(), defaults = defaults, now = now)
}

/** "Not now" on the start page. */
fun AppContainer.dismissHealthConnectBanner() = HKReadiness.dismissBanner(ownerIDProvider(), defaults)

/** The app came to the front. Health data is read for whoever is signed in, and for nobody before that. */
suspend fun AppContainer.healthSyncAppOpened() {
    if (authStore.phase is AuthStore.Phase.Authenticated) healthSync?.appOpened()
}
