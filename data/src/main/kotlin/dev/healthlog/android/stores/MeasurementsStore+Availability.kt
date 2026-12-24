package dev.healthlog.android.stores

import dev.healthlog.android.repositories.availableKinds
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.EndpointFailureDiagnostics
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import kotlinx.coroutines.CancellationException

/**
 * Which kinds have readings at all. True when an answer was published, also an
 * empty one: an account without readings and a read that was refused look alike
 * in [MeasurementsStore.availableKinds], and only one of them is a failure.
 */
suspend fun MeasurementsStore.loadAvailability(): Boolean {
    val lease = captureAuthenticatedSessionLease()
    if (lease == null) {
        refuse(StoreEffectDiagnostics.Refusal.leaseUnavailable)
        return false
    }
    try {
        val kinds = repo.availableKinds()
        if (!lease.isCurrent()) {
            refuse(retired(lease))
            return false
        }
        availableKinds = availableKinds + kinds
        onAvailabilityDidChange?.invoke(availableKinds)
        return true
    } catch (cancellation: CancellationException) {
        refuse(retired(lease))
        throw cancellation
    } catch (error: Exception) {
        if (!lease.isCurrent()) {
            refuse(retired(lease))
            return false
        }
        val wasGivenUp = EndpointFailureDiagnostics.classify(error) == null
        refuse(if (wasGivenUp) StoreEffectDiagnostics.Refusal.loadInterrupted else StoreEffectDiagnostics.Refusal.loadFailed)
        HLLog.api.info("MeasurementsStore.loadAvailability best-effort drop: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
        return false
    }
}

/** Another account is here, or only this read was given up. The two lead somebody who looks for the reason to different places. */
private fun retired(lease: AuthenticatedSessionLease): StoreEffectDiagnostics.Refusal =
    if (lease.ownsRegistryGeneration) StoreEffectDiagnostics.Refusal.loadInterrupted else StoreEffectDiagnostics.Refusal.leaseRetired

private fun refuse(refusal: StoreEffectDiagnostics.Refusal) =
    StoreEffectDiagnostics.recordRefusal(refusal, StoreEffectDiagnostics.Store.measurements)
