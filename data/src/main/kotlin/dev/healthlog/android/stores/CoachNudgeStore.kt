package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.services.ai.CoachNudgeStatus
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.Job

/** The dot at the coach: he wrote something nobody has read. */
class CoachNudgeStore(
    private val fetchStatus: (suspend () -> CoachNudgeStatus)? = null,
    private val postSeen: (suspend () -> Unit)? = null,
) : LogoutClearable {
    constructor(service: CoachServerService) : this(fetchStatus = { service.nudgeStatus() }, postSeen = { service.markCoachSeen() })

    var unread by mutableStateOf(false)
        private set
    var nudgedAt: Instant? by mutableStateOf(null)
        private set
    private var inFlight: Job? = null

    /** A failure leaves the dot as it is and never lights it. */
    suspend fun refresh(coachEnabled: Boolean, online: Boolean) {
        if (!coachEnabled) {
            unread = false
            nudgedAt = null
            return
        }
        val fetchStatus = fetchStatus
        if (!online || fetchStatus == null) return
        inFlight?.let { return it.join() }
        val task = Task { tryOrNull { fetchStatus() }?.let(::apply) }
        inFlight = task
        // Not after the `join`: it ends with whoever waits, and a handle left behind would let nobody ask again.
        task.invokeOnCompletion { if (inFlight === task) inFlight = null }
        task.join()
    }

    /** Out as soon as the coach is open. The next refresh lights it again if the server did not hear it. */
    fun markSeenOptimistically(): Job? {
        unread = false
        val postSeen = postSeen ?: return null
        return Task { tryOrNull { postSeen() } }
    }

    private fun apply(status: CoachNudgeStatus) {
        unread = status.unread
        nudgedAt = status.nudgedAt
    }

    override fun clearOnLogout() {
        inFlight?.cancel()
        inFlight = null
        unread = false
        nudgedAt = null
    }
}

// omitted: focusFilterConfig: Android has no focus filter of an app
// omitted: seedForTesting: tests answer the request
