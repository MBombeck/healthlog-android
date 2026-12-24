package dev.healthlog.android.services

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Asks the phone who is holding it: finger or face, else the code, pattern or password of the phone. */
object BiometricGate {
    sealed interface Result {
        data object Success : Result
        data object UserCanceled : Result

        /** The phone has no lock at all, so there is nothing to ask for. */
        data class Unavailable(val message: String) : Result
        data class Failed(val message: String) : Result
    }

    val localizedReason: String
        get() = localized("applock.prompt.reason")

    fun isAvailable(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /**
     * @param confirmCredential shows the page of the system for the code of the
     * phone and says whether it was right. Only Android 9 needs it, whose
     * dialog takes no code.
     */
    suspend fun evaluate(activity: Activity, reason: String = localizedReason, confirmCredential: suspend (Intent) -> Boolean): Result {
        if (!isAvailable(activity)) return Result.Unavailable("no screen lock")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return evaluateBeforeQ(activity, reason, confirmCredential)
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                prompt(activity, reason).authenticate(signal, activity.mainExecutor, Callback(continuation))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun prompt(activity: Activity, reason: String): BiometricPrompt {
        val builder = BiometricPrompt.Builder(activity).setTitle(reason)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setDeviceCredentialAllowed(true)
        }
        return builder.build()
    }

    /** The page of the system takes the finger as well. */
    @Suppress("DEPRECATION")
    private suspend fun evaluateBeforeQ(activity: Activity, reason: String, confirmCredential: suspend (Intent) -> Boolean): Result {
        val page = activity.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(reason, null)
            ?: return Result.Unavailable("no screen lock")
        return if (confirmCredential(page)) Result.Success else Result.UserCanceled
    }

    private class Callback(private val continuation: CancellableContinuation<Result>) : BiometricPrompt.AuthenticationCallback() {
        private fun finish(result: Result) {
            if (continuation.isActive) continuation.resume(result)
        }

        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = finish(Result.Success)

        /** One wrong finger is no end: the dialog stays and asks again. */
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
            val message = errString?.toString().orEmpty()
            finish(
                when (errorCode) {
                    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> Result.UserCanceled
                    BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL -> Result.Unavailable(message)
                    else -> Result.Failed(message)
                },
            )
        }
    }
}

// omitted: localizedFallbackTitle, applock_prompt_fallback: the dialog of the system has its own words for the code of the phone
