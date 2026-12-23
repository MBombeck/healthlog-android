package dev.healthlog.android.porting

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Job

// region observation
class HLSheetAction(val isEnabled: Boolean, val perform: suspend () -> Boolean)

class HLSheetActionRunner {
    var isRunning by mutableStateOf(false)
        private set

    suspend fun run(action: HLSheetAction): Boolean {
        if (isRunning || !action.isEnabled) return false
        isRunning = true
        try {
            return action.perform()
        } finally {
            isRunning = false
        }
    }
}
// endregion

// region task
class ForegroundReload(private val load: suspend () -> Unit) {
    // @ObservationIgnored: a plain property, nothing redraws when it changes.
    private var lastForegroundLoadAt: Instant? = null
    internal var foregroundRevalidationTask: Job? = null
        private set

    fun startForegroundRevalidation(now: Instant = HLClock.now()): Job? {
        foregroundRevalidationTask?.let { return it }
        if (!shouldRunForegroundLoad(now)) return null
        val task = Task {
            load()
            lastForegroundLoadAt = now
            foregroundRevalidationTask = null
        }
        foregroundRevalidationTask = task
        return task
    }

    private fun shouldRunForegroundLoad(now: Instant): Boolean {
        val last = lastForegroundLoadAt ?: return true
        return Duration.between(last, now) >= foregroundRevalidateThrottle
    }

    private companion object {
        val foregroundRevalidateThrottle: Duration = Duration.ofSeconds(30)
    }
}
// endregion
