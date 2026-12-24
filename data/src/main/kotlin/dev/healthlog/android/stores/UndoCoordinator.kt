package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** The one "Undo" of the app. A new one takes the place of the last, whose deletion then stands. */
class UndoCoordinator(
    /** How long something that goes by itself has to stay for this person, for the seconds it would stay. iOS 1.7 gives everybody five. */
    private val readingTime: (seconds: Double) -> Double = { it },
) : LogoutClearable {
    enum class DismissReason { undone, expired, userDismissed, cancelled }

    class Action(
        val id: UUID,
        /** Ready to show. */
        val message: String,
        /** Seconds. */
        val ttl: Double,
        val expiresAt: Instant,
        val undo: suspend () -> Unit,
    )

    var current: Action? by mutableStateOf(null)
        private set
    var lastDismissReason: DismissReason? = null
        private set
    private var expirationTask: Job? = null

    fun enqueue(message: String, ttl: Double = 5.0, undo: suspend () -> Unit): Action {
        expirationTask?.cancel()
        val stays = maxOf(ttl, readingTime(ttl))
        val action = Action(UUID.randomUUID(), message, stays, HLClock.now().addingTimeInterval(stays), undo)
        current = action
        lastDismissReason = null
        expirationTask = Task {
            delay(stays.seconds)
            if (current?.id != action.id) return@Task
            current = null
            lastDismissReason = DismissReason.expired
            expirationTask = null
        }
        return action
    }

    suspend fun performUndo() {
        val action = current ?: return
        clear(DismissReason.undone)
        action.undo()
    }

    /** Without undoing anything. */
    fun dismiss(reason: DismissReason = DismissReason.userDismissed) {
        if (current != null) clear(reason)
    }

    private fun clear(reason: DismissReason) {
        expirationTask?.cancel()
        expirationTask = null
        current = null
        lastDismissReason = reason
    }

    /** Its text can name a medication. iOS leaves it up for its five seconds. */
    override fun clearOnLogout() {
        dismiss(DismissReason.cancelled)
        lastDismissReason = null
    }
}
