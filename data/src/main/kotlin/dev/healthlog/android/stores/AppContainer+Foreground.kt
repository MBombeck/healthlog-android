package dev.healthlog.android.stores

import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.TreatmentSeriesCapability
import dev.healthlog.android.repositories.ResolvedSlotsRoute
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.MedicationFreshnessDeadline
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The app opens or comes back: which areas are on, and what the server can do. */
suspend fun AppContainer.foregroundNetworkRevalidate(authenticated: Boolean, force: Boolean = false) {
    if (!authenticated || !foregroundNetworkThrottle.shouldRun(force)) return
    coroutineScope {
        launch { moduleGate.load() }
        // Written while the app was away: the dot at the coach is lit on the way back.
        launch { overview.coachNudgeStore.refresh(coachEnabled = moduleGate.isEnabled(ModuleKey.coach), online = true) }
        launch { refreshServerCapabilitiesIfStale() }
        // Closed on another device, or here without a network.
        launch { overview.dismissedHintsStore.refresh() }
    }
}

/** `dashboardSummary` of `ForegroundPassPlan.swift`. In a task of its own: a new pass ends the waiting, not the read. */
suspend fun AppContainer.foregroundDashboardSummary() = Task { overview.dashboardStore.refresh() }.join()

/** `insightsWarm` of `ForegroundPassPlan.swift`: what the server writes once a day, and the day itself. */
suspend fun AppContainer.foregroundInsightsWarm() = coroutineScope {
    launch { overview.reloadDaily() }
    insightsPrefetch.warmAndAwait()
}

/** What the server can do, all from one answer. A failure leaves what is known. */
suspend fun AppContainer.refreshMedicationSlotGate(): List<String>? {
    val info: ServerVersionInfo = tryOrNull { api.fetchServerVersion() } ?: return null
    medicationSlotGate.apply(info)
    MedicationCapabilities.record(MedicationCapabilities.flags(inFeatures = info.features), defaults = defaults)
    ResolvedSlotsRoute.record(info.features, defaults = defaults)
    ServerFeatureKeys.record(info.features, defaults = defaults)
    KnownServerVersion.record(info, defaults = defaults)
    TreatmentSeriesCapability.noteServerVersion(info.version, defaults = defaults)
    return info.features
}

/** The writes that waited go out, if the server answers. */
suspend fun AppContainer.foregroundDrainOutboxIfReachable() {
    if (reachability.confirmedReachable()) outboxReplay.runOnce()
}

/** Keeps the cache small, once an hour, and lets nobody wait for it. */
fun AppContainer.sweepSWRCacheOnForeground(force: Boolean = false) {
    if (!swrCacheSweepThrottle.shouldRun(force)) return
    background.launch {
        val dropped = swr.foregroundMaintenanceSweep()
        if (dropped > 0) HLLog.cache.info("Foreground SWR cache sweep, dropped=$dropped")
    }
}

/** A report that was shared yesterday does not stay on the phone. */
fun AppContainer.sweepReportFilesOnForeground() {
    background.launch(Dispatchers.IO) { overview.sweepReportFiles() }
}

/** Asks whether anything changed, where the server can say so. */
suspend fun AppContainer.checkMedicationFreshness() {
    if (!MedicationCapabilities.isOpen(MedicationCapability.medicationsLastUpdated, defaults)) return
    // The check has one place. A request that hangs must not block the next ones behind it.
    val state = MedicationFreshnessDeadline.handshake(syncStateRepo) ?: return
    medicationsStore.reconcileFreshness(serverStamp = MedicationFreshnessStamp(state))
}

fun AppContainer.startMedicationFreshnessCheck() = medicationsStore.startFreshnessCheck { checkMedicationFreshness() }

/** The app opens or comes back. Old doses are shown neutral until the server answered. */
suspend fun AppContainer.revalidateDoseStateOnOpen() {
    if (medicationsStore.captureAuthenticatedSessionLease() == null) return
    medicationsStore.refreshDoseStateIfStale()
    startMedicationFreshnessCheck()
    medicationsStore.startForegroundRevalidation()
}

// omitted: shouldRunForegroundCheapMembers, beginForegroundCheapMembers, restoreForegroundCheapThrottle: the pass over every area of the app, with the shell
// omitted: wireCacheSweepHook, wireMoodReminderBackgroundRearm: what a wake in the background does, with the sync and the mood reminder
// inlined: wireMedicationReconcileHook: the hourly job calls refreshForReminders
