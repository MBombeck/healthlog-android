package dev.healthlog.android.stores

import dev.healthlog.android.repositories.ResolvedSlotsRoute
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.MedicationFreshnessDeadline
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability

/** What the server can do, all from one answer. A failure leaves what is known. */
suspend fun AppContainer.refreshServerCapabilities(): List<String>? {
    val info: ServerVersionInfo = tryOrNull { api.fetchServerVersion() } ?: return null
    medicationSlotGate.apply(info)
    MedicationCapabilities.record(MedicationCapabilities.flags(inFeatures = info.features), defaults = defaults)
    ResolvedSlotsRoute.record(info.features, defaults = defaults)
    ServerFeatureKeys.record(info.features, defaults = defaults)
    KnownServerVersion.record(info, defaults = defaults)
    return info.features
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
