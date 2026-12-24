package dev.healthlog.android.services

import dev.healthlog.android.models.auth.StepUpMethod
import dev.healthlog.android.models.auth.StepUpMintBody
import dev.healthlog.android.models.auth.StepUpMintResponse
import dev.healthlog.android.repositories.AccountSecurityRepository
import dev.healthlog.android.util.fromRawValue

/** A proof the server gave out for one action. Never logged. */
data class StepUpElevation(val token: String, val method: StepUpMethod, val satisfiesFreshFactor: Boolean) {
    override fun toString() = "StepUpElevation(${method.rawValue})"
}

/** Holds a proof until it is used once. A request that failed before the server spent it puts it back. */
class ConsumableElevation(elevation: StepUpElevation) {
    private var value: StepUpElevation? = elevation

    @Synchronized
    fun consume(): StepUpElevation? = value.also { value = null }

    @Synchronized
    internal fun restore(elevation: StepUpElevation) {
        if (value == null) value = elevation
    }

    val satisfiesFreshFactor: Boolean
        @Synchronized get() = value?.satisfiesFreshFactor ?: false
    val isSpent: Boolean
        @Synchronized get() = value == null
}

class StepUpElevationService(private val repo: AccountSecurityRepository) {
    suspend fun elevatePassword(password: String): ConsumableElevation = wrap(repo.stepUpMint(StepUpMintBody.Password(password)), StepUpMethod.password)

    suspend fun elevateTotp(code: String): ConsumableElevation = wrap(repo.stepUpMint(StepUpMintBody.Totp(code)), StepUpMethod.totp)

    private fun wrap(mint: StepUpMintResponse, fallback: StepUpMethod) = ConsumableElevation(
        StepUpElevation(mint.elevation, StepUpMethod.entries.fromRawValue(mint.method) ?: fallback, mint.satisfiesFreshFactor),
    )
}

// inlined: elevate: elevatePassword and elevateTotp, the two have the same types
// omitted: elevateWithPasskey: a passkey is used in the browser, see AccountSecurityBodies.kt
