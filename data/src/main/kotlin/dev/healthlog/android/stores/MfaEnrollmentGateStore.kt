package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.MfaEnrollmentRepository
import dev.healthlog.android.repositories.MfaEnrollmentStatus
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.MfaOpenPath
import dev.healthlog.android.services.engageMfaEnrollmentHold
import dev.healthlog.android.services.invalidateAuthMeSnapshot
import dev.healthlog.android.services.isMfaEnrollmentHeld
import dev.healthlog.android.services.releaseMfaEnrollmentHold
import dev.healthlog.android.services.setMfaEnrollmentOpenPaths
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Whether a second factor has to be set up first. Read again at every sign-in, never kept. */
class MfaEnrollmentGateStore(
    private val repo: MfaEnrollmentRepository,
    private val hold: MfaEnrollmentHoldControl = MfaEnrollmentHoldControl.none,
    private val defaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    var isRequired by mutableStateOf(false)
        private set

    /** The deadline that is still ahead. The page never rises on it. */
    var graceDueAt: Instant? by mutableStateOf(null)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** The deadline that has passed. */
    var requiredSinceDueAt: Instant? by mutableStateOf(null)
        private set

    /**
     * The server refused a request of this session. A mirror of the hold of
     * the client, written in one place: whoever wants the page down releases
     * the hold and reads it back.
     */
    var isEnforcedByServer by mutableStateOf(false)
        private set
    var isRechecking by mutableStateOf(false)
        private set

    /** The last look the person asked for found no factor. */
    var recheckFoundNoFactor by mutableStateOf(false)
        private set

    /** An error raises nothing. */
    suspend fun refresh() {
        read()
        adoptHold()
    }

    private suspend fun read() {
        error = null
        try {
            val reading = repo.fetchEnrollmentReading()
            hold.adoptOpenPaths(reading.openPaths)
            when (val status = reading.status) {
                is MfaEnrollmentStatus.None, is MfaEnrollmentStatus.Grace -> {
                    isRequired = false
                    graceDueAt = status.graceDueAt
                    requiredSinceDueAt = null
                    hold.release()
                }
                is MfaEnrollmentStatus.Required -> {
                    isRequired = true
                    graceDueAt = null
                    requiredSinceDueAt = reading.requiredSinceDueAt
                }
                is MfaEnrollmentStatus.Unknown -> Unit
            }
            hasLoaded = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (err: Exception) {
            error = err as? HLError ?: HLError.Unknown(err.toString())
        }
    }

    fun clearError() {
        error = null
    }

    /** The only writer of [isEnforcedByServer]. */
    private suspend fun adoptHold() {
        val held = hold.isHeld()
        isEnforcedByServer = held
        if (!held) return
        isRequired = true
        hasLoaded = true
        graceDueAt = null
    }

    /** The hold of the client changed. */
    suspend fun syncWithHold() = adoptHold()

    /**
     * One new look after the person came back. The read stays open during the
     * hold; only when it needed a new token is the hold lifted for a second
     * one, and put back when that fails too. True when the page came down.
     */
    suspend fun recheck(userInitiated: Boolean = false): Boolean {
        if (isRechecking) return !isEnforcedByServer
        isRechecking = true
        try {
            val wasHeld = hold.isHeld()
            // The client shares one answer for a few seconds. This has to ask the server.
            hold.forgetAccountRead()
            read()
            if (error == HLError.MfaEnrollmentRequired) {
                hold.release()
                read()
                if (error != null && wasHeld) hold.engage()
            }
            adoptHold()
            val lifted = !isEnforcedByServer
            if (lifted) recheckFoundNoFactor = false else if (userInitiated) recheckFoundNoFactor = true
            return lifted
        } finally {
            isRechecking = false
        }
    }

    override fun clearOnLogout() {
        isRequired = false
        graceDueAt = null
        requiredSinceDueAt = null
        isEnforcedByServer = false
        isRechecking = false
        recheckFoundNoFactor = false
        // The next account is asked for itself.
        defaults.removeObject(forKey = graceDismissedDefaultsKey)
        hasLoaded = false
        error = null
        Task { hold.release() }
    }

    companion object {
        /** Only while the deadline is ahead, the page is down and the notice was not hidden for this very deadline. */
        fun showsGraceNotice(graceDueAt: Instant?, isRequired: Boolean, dismissedDueAt: String, now: Instant = HLClock.now()): Boolean {
            if (graceDueAt == null || isRequired || graceDueAt <= now) return false
            return dismissedDueAt != graceDismissalToken(graceDueAt)
        }

        /** What hiding the notice stores: a new deadline asks again. */
        fun graceDismissalToken(dueAt: Instant): String = dueAt.epochSecond.toString()

        const val graceDismissedDefaultsKey = "hl.mfaEnroll.graceDismissedDueAt"

        /** "Required" alone is not enough: the server may still serve this session. */
        fun shouldGate(hasLoaded: Boolean, isEnforcedByServer: Boolean): Boolean = hasLoaded && isEnforcedByServer

        fun showsRequiredNotice(hasLoaded: Boolean, isRequired: Boolean, isEnforcedByServer: Boolean): Boolean =
            hasLoaded && isRequired && !isEnforcedByServer
    }
}

/** The store's handle on the hold of the client. */
class MfaEnrollmentHoldControl(
    val engage: suspend () -> Unit,
    val release: suspend () -> Unit,
    val isHeld: suspend () -> Boolean = { false },
    val forgetAccountRead: suspend () -> Unit = {},
    val adoptOpenPaths: suspend (List<MfaOpenPath>?) -> Unit = {},
) {
    companion object {
        val none = MfaEnrollmentHoldControl(engage = {}, release = {})

        fun live(api: APIClient) = MfaEnrollmentHoldControl(
            engage = { api.engageMfaEnrollmentHold() },
            release = { api.releaseMfaEnrollmentHold() },
            isHeld = { api.isMfaEnrollmentHeld() },
            forgetAccountRead = { withContext(api.isolation) { api.invalidateAuthMeSnapshot() } },
            adoptOpenPaths = { api.setMfaEnrollmentOpenPaths(it) },
        )
    }
}

// omitted: seedForTesting: tests go through the server
