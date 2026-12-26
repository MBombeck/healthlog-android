package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AuthSession
import dev.healthlog.android.models.auth.ChangePasswordValidation
import dev.healthlog.android.models.auth.MfaDisableRequestBody
import dev.healthlog.android.models.auth.MfaStatus
import dev.healthlog.android.models.auth.TotpSetupResponse
import dev.healthlog.android.repositories.AccountSecurityRepository
import dev.healthlog.android.services.ConsumableElevation
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.services.SecurityStepUp
import dev.healthlog.android.services.StepUpElevationService
import dev.healthlog.android.services.TwoFactorManagement
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

sealed interface ChangePasswordOutcome {
    data object Success : ChangePasswordOutcome
    data class Validation(val failure: ChangePasswordValidation.Failure) : ChangePasswordOutcome
    data object StepUpRequired : ChangePasswordOutcome
    data object WrongCurrentPassword : ChangePasswordOutcome
    data class Failure(val message: String) : ChangePasswordOutcome
}

/** The password and the second factor of the account. */
class AccountSecurityStore(
    private val repo: AccountSecurityRepository,
    private val stepUp: StepUpElevationService? = null,
    /** Takes the new tokens a changed password brings. Without it this device would be signed out. */
    internal var adoptSession: (suspend (AuthSession) -> Unit)? = null,
) : LogoutClearable {
    var isSaving by mutableStateOf(false)
        private set
    var outcome: ChangePasswordOutcome? by mutableStateOf(null)
        private set

    suspend fun changePassword(current: String, new: String, confirm: String) {
        if (isSaving) return
        ChangePasswordValidation.validate(current, new, confirm)?.let {
            outcome = ChangePasswordOutcome.Validation(it)
            return
        }
        isSaving = true
        outcome = null
        try {
            repo.changePassword(current, new, confirm)?.let { adoptSession?.invoke(it) }
            outcome = ChangePasswordOutcome.Success
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: HLError) {
            outcome = classify(error)
        } catch (error: Exception) {
            outcome = ChangePasswordOutcome.Failure(LogSanitizer.redact(error.toString()))
        } finally {
            isSaving = false
        }
    }

    fun clearOutcome() {
        outcome = null
    }

    override fun clearOnLogout() {
        outcome = null
        isSaving = false
        twoFactor = TwoFactorState.Idle
        isBusy = false
        actionError = null
        revealedRecoveryCodes = null
        pendingTotpSetup = null
    }

    // MARK: - Second factor

    sealed interface TwoFactorState {
        data object Idle : TwoFactorState
        data object Loading : TwoFactorState

        /** The server is too old to change it from an app. */
        data object Unavailable : TwoFactorState
        data class Loaded(val status: MfaStatus) : TwoFactorState
        data class Failed(val message: String) : TwoFactorState
    }

    var twoFactor: TwoFactorState by mutableStateOf(TwoFactorState.Idle)
        private set
    var isBusy by mutableStateOf(false)
        private set
    var actionError: String? by mutableStateOf(null)
        private set

    /** Shown once. Whoever shows them takes them out of here. */
    private var revealedRecoveryCodes: List<String>? = null

    /** The secret of an authenticator that is not confirmed yet. */
    var pendingTotpSetup: TotpSetupResponse? by mutableStateOf(null)
        private set

    private val status: MfaStatus?
        get() = (twoFactor as? TwoFactorState.Loaded)?.status
    val isTotpEnabled: Boolean
        get() = status?.totp?.enabled ?: false
    val hasSecondFactor: Boolean
        get() = status?.let { it.totp.enabled || it.webauthn.isNotEmpty() } ?: false

    suspend fun loadTwoFactor() {
        twoFactor = TwoFactorState.Loading
        actionError = null
        twoFactor = try {
            if (TwoFactorManagement.isAvailable(on = repo.serverVersion())) TwoFactorState.Loaded(repo.mfaStatus()) else TwoFactorState.Unavailable
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            TwoFactorState.Failed(userMessage(`for` = error))
        }
    }

    suspend fun refreshTwoFactorStatus() {
        if (twoFactor !is TwoFactorState.Loaded) return
        try {
            twoFactor = TwoFactorState.Loaded(repo.mfaStatus())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            actionError = userMessage(`for` = error)
        }
    }

    fun clearActionError() {
        actionError = null
    }

    fun consumeRevealedRecoveryCodes(): List<String>? = revealedRecoveryCodes.also { revealedRecoveryCodes = null }

    fun clearPendingTotpSetup() {
        pendingTotpSetup = null
    }

    suspend fun mintPassword(password: String): ConsumableElevation = (stepUp ?: throw HLError.Unknown("Step-up unavailable")).elevatePassword(password)

    suspend fun mintTotp(code: String): ConsumableElevation = (stepUp ?: throw HLError.Unknown("Step-up unavailable")).elevateTotp(code)

    suspend fun beginTotpSetup(elevation: ConsumableElevation) = run(elevation) { token -> pendingTotpSetup = repo.totpSetup(elevation = token) }

    suspend fun confirmTotp(code: String, elevation: ConsumableElevation) = run(elevation) { token ->
        revealedRecoveryCodes = repo.totpConfirm(code, elevation = token).recoveryCodes
        pendingTotpSetup = null
        refreshTwoFactorStatus()
    }

    suspend fun disableTotp(code: String, method: MfaDisableRequestBody.Method, elevation: ConsumableElevation) = run(elevation) { token ->
        repo.disableTotp(code, method, elevation = token)
        refreshTwoFactorStatus()
    }

    suspend fun regenerateRecoveryCodes(elevation: ConsumableElevation) = run(elevation) { token ->
        revealedRecoveryCodes = repo.regenerateRecoveryCodes(elevation = token).recoveryCodes
        refreshTwoFactorStatus()
    }

    suspend fun renameSecurityKey(id: String, name: String, elevation: ConsumableElevation) = run(elevation) { token ->
        repo.renameSecurityKey(id, name, elevation = token)
        refreshTwoFactorStatus()
    }

    suspend fun deleteSecurityKey(id: String, elevation: ConsumableElevation) = run(elevation) { token ->
        repo.deleteSecurityKey(id, elevation = token)
        refreshTwoFactorStatus()
    }

    /** One change at a time. The proof is taken out first and put back when the server did not spend it. */
    private suspend fun run(elevation: ConsumableElevation, body: suspend (token: String) -> Unit) {
        if (isBusy) return
        val proof = elevation.consume()
        if (proof == null) {
            actionError = localized("settings.security.twoFactor.error.reverify")
            return
        }
        isBusy = true
        actionError = null
        try {
            body(proof.token)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            actionError = when {
                error is HLError && SecurityStepUp.isMfaNotEnrolled(error) -> localized("settings.security.twoFactor.error.notEnrolled")
                error is HLError && SecurityStepUp.isRequired(error) -> localized("settings.security.twoFactor.error.reverify")
                else -> {
                    elevation.restore(proof)
                    userMessage(`for` = error)
                }
            }
        } finally {
            isBusy = false
        }
    }

    companion object {
        internal fun classify(err: HLError): ChangePasswordOutcome = when {
            SecurityStepUp.isRequired(err) -> ChangePasswordOutcome.StepUpRequired
            err is HLError.Server && err.fromElsewhere -> ChangePasswordOutcome.Failure(err.userFacingDescription)
            err is HLError.Server && err.refuses(401) -> ChangePasswordOutcome.WrongCurrentPassword
            err is HLError.Server && err.message.isNotEmpty() -> ChangePasswordOutcome.Failure(err.message)
            else -> ChangePasswordOutcome.Failure(err.localizedDescription)
        }

        internal fun userMessage(`for`: Throwable): String = (`for` as? HLError)?.userFacingDescription ?: LogSanitizer.redact(`for`.toString())
    }
}

// inlined: mint: mintPassword and mintTotp, the two have the same types
// omitted: mintWithPasskey: a passkey is used in the browser, see AccountSecurityBodies.kt
