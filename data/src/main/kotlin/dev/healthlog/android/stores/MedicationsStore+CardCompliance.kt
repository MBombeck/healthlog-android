package dev.healthlog.android.stores

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.stores.MedicationsStore.ComplianceCardSnapshot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Without a plan there is no adherence at all; with one, nobody knows it. */
fun MedicationsStore.Companion.offlineSnapshot(`for`: Medication): ComplianceCardSnapshot =
    if (`for`.schedule.entries.any { it.effectiveTimes.isNotEmpty() }) {
        ComplianceCardSnapshot.unavailable
    } else {
        ComplianceCardSnapshot(rate7 = null, rate30 = null)
    }

/** Null while the server is being asked. No number here is worked out on the device. */
fun MedicationsStore.cardComplianceSnapshot(`for`: Medication): ComplianceCardSnapshot? {
    complianceCardSnapshots[`for`.id]?.let { return it }
    return if (`for`.id in failedComplianceFetchIDs) MedicationsStore.offlineSnapshot(`for`) else null
}

suspend fun MedicationsStore.refreshAllCardComplianceSnapshots() {
    refreshAllCardComplianceSnapshots(captureAuthenticatedSessionLease() ?: return)
}

internal suspend fun MedicationsStore.refreshAllCardComplianceSnapshots(sessionLease: AuthenticatedSessionLease) {
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    val active = medications.filter { it.countsAsActive && it.tracksIntake }.map { it.id }
    if (active.isEmpty()) return
    // One request for all; what it leaves out is asked for one by one.
    val covered = refreshCardComplianceViaBatch(sessionLease)
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    val toFetch = active.filter { it !in covered && it !in inFlightComplianceFetchIDs }
    val slots = Semaphore(MedicationsStore.complianceFanoutConcurrency)
    coroutineScope {
        for (medicationID in toFetch) {
            launch { slots.withPermit { refreshCardComplianceSnapshot(medicationID, sessionLease) } }
        }
    }
}

suspend fun MedicationsStore.refreshAllCardComplianceSnapshotsThrottled(now: Instant = HLClock.now()) {
    refreshAllCardComplianceSnapshotsThrottled(now, captureAuthenticatedSessionLease() ?: return)
}

/** The same medications within half a minute are not asked for again. */
internal suspend fun MedicationsStore.refreshAllCardComplianceSnapshotsThrottled(
    now: Instant = HLClock.now(),
    sessionLease: AuthenticatedSessionLease,
) {
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    val active = medications.filter { it.countsAsActive && it.tracksIntake }.map { it.id }.toSet()
    val last = lastComplianceFanoutAt
    if (active == lastComplianceFanoutIDs && last != null && now.timeIntervalSince(last) < MedicationsStore.complianceFanoutThrottle) return
    lastComplianceFanoutIDs = active
    lastComplianceFanoutAt = now
    try {
        refreshAllCardComplianceSnapshots(sessionLease)
    } finally {
        // Left before every card had its answer: the next one who asks is not turned away.
        if (active.any { it !in complianceCardSnapshots && it !in failedComplianceFetchIDs }) lastComplianceFanoutAt = null
    }
}

// inlined: startCardComplianceFanout: refreshAllCardComplianceSnapshotsThrottled, which the store starts as medicationsFanoutTask
