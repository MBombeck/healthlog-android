package dev.healthlog.android.stores

import dev.healthlog.android.models.AuthSession
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.stores.AuthStore.AuthAttempt
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** Null while nobody is signed in. */
val AuthStore.authenticatedRouteOwner: PostAuthenticationRouteInput.Owner?
    get() = AuthStore.sessionOwner(`in` = phase)?.let { PostAuthenticationRouteInput.Owner(id = it, generation = authSessionGeneration) }

// MARK: - One authentication transition

internal fun AuthStore.beginAuthAttempt(): AuthAttempt {
    authAttemptGeneration += 1
    publishWorkingState(true)
    publishError(null)
    return AuthAttempt(generation = authAttemptGeneration, entryPhase = phase, admissionGeneration = authSessionGeneration)
}

internal fun AuthStore.isCurrent(attempt: AuthAttempt): Boolean =
    attempt.generation == authAttemptGeneration && attempt.entryPhase == phase && attempt.admissionGeneration == authSessionGeneration

/** Every way in ends here. */
internal fun AuthStore.acceptSession(session: AuthSession, `for`: AuthAttempt): Boolean {
    if (!isCurrent(`for`)) {
        HLLog.auth.warning("A late authentication result was refused, the attempt is no longer current")
        return false
    }
    clearMfaState()
    clearPasswordFallback()
    admitAuthenticating(session.user)
    return true
}

internal fun AuthStore.revealPasswordFallback(`for`: AuthAttempt): Boolean {
    if (!isCurrent(`for`)) return false
    publishPasswordFallbackRevealed(true)
    return true
}

internal fun AuthStore.clearPasswordFallback() = publishPasswordFallbackRevealed(false)

internal fun AuthStore.acceptMfaChallenge(ticket: String, methods: List<MfaMethod>, `for`: AuthAttempt): Boolean {
    if (!isCurrent(`for`)) return false
    beginMfaChallenge(ticket, methods)
    return true
}

/** Closed by the person. Says nothing and leaves a challenge up. */
internal fun AuthStore.acceptBenignCancellation(@Suppress("UNUSED_PARAMETER") `for`: AuthAttempt) =
    HLLog.auth.debug("Auth flow cancelled by the user")

internal fun AuthStore.Companion.indicatesDeadMfaTicket(err: HLError): Boolean {
    if (err !is HLError.Server || err.status != 401 || err.fromElsewhere) return false
    val normalized = err.message.lowercase()
    return "expired" in normalized || "challenge" in normalized
}

/** A late attempt says nothing. */
internal fun AuthStore.failAttempt(error: HLError, `for`: AuthAttempt): Boolean {
    if (!isCurrent(`for`)) return false
    publishError(error)
    return true
}

/** The spinner belongs to the newest attempt. */
internal fun AuthStore.finishAuthAttempt(attempt: AuthAttempt) {
    if (attempt.generation == authAttemptGeneration) publishWorkingState(false)
}

/** [classify] says what a failure means, where that differs. */
internal suspend fun AuthStore.runAttempt(classify: ((HLError, AuthAttempt) -> Unit)? = null, body: suspend (AuthAttempt) -> Unit) {
    val attempt = beginAuthAttempt()
    try {
        body(attempt)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: HLError.Canceled) {
        acceptBenignCancellation(attempt)
    } catch (err: HLError) {
        if (classify != null) {
            classify(err, attempt)
        } else {
            failAttempt(err, `for` = attempt)
            HLLog.auth.error("Auth error: ${err.logLabel}")
        }
    } catch (_: Exception) {
        failAttempt(HLError.Unknown(localized("Something went wrong. Please try again.")), `for` = attempt)
        HLLog.auth.error("Unknown auth error")
    } finally {
        finishAuthAttempt(attempt)
    }
}
