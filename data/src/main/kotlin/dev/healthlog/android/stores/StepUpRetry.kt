package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.services.SecurityStepUp
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/** For an action the server wants proof for: asks, keeps the proof until the second attempt, and forgets it. */
class StepUpRetry(private val now: () -> Instant = HLClock::now) {
    var isRequested by mutableStateOf(false)
        private set
    private var elevation: String? = null
    private var suppliedAt: Instant? = null

    /** `true` when the page asks now, `false` when the refusal is about something else. */
    fun requestIfProofRefusal(error: Throwable): Boolean {
        if (!SecurityStepUp.asksForProof(error)) return false
        elevation = null
        isRequested = true
        return true
    }

    fun require() {
        elevation = null
        suppliedAt = null
        isRequested = true
    }

    fun supply(token: String) {
        elevation = token
        suppliedAt = now()
        isRequested = false
    }

    fun cancel() {
        elevation = null
        suppliedAt = null
        isRequested = false
    }

    /** Good once, and not for longer than the server takes it. */
    fun take(): String? {
        val token = elevation.takeIf { suppliedAt?.let { now().timeIntervalSince(it) < maximumAge } == true }
        elevation = null
        suppliedAt = null
        return token
    }

    companion object {
        /** Seconds. */
        const val maximumAge = 4.0 * 60
        val requiredMessage: String
            get() = localized("stepUp.record.required")
    }
}
