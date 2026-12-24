package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.util.Task
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** The one place for a new record that is celebrated. A new one takes the place of the last. */
class CelebrationCoordinator : LogoutClearable {
    var current: PersonalRecord? by mutableStateOf(null)
        private set
    private var dismissTask: Job? = null

    /** [ttl] in seconds. */
    fun celebrate(record: PersonalRecord, ttl: Double = defaultTTL) {
        dismissTask?.cancel()
        current = record
        dismissTask = Task {
            delay(ttl.seconds)
            if (current?.id != record.id) return@Task
            current = null
            dismissTask = null
        }
    }

    fun dismiss() {
        dismissTask?.cancel()
        dismissTask = null
        current = null
    }

    override fun clearOnLogout() = dismiss()

    companion object {
        /** A little longer than the picture itself. */
        const val defaultTTL = 4.0
    }
}
