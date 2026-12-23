package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.util.Task
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * A dose that waited had been recorded elsewhere. iOS says so with a quiet
 * notification; those come with the reminder package, and until then the shell
 * shows the same two lines.
 */
class AlreadyTakenNoticeStore(private val hold: Duration = 6.seconds) : LogoutClearable {
    var current: MedicationAlreadyTaken? by mutableStateOf(null)
        private set
    private var expiry: Job? = null

    fun show(already: MedicationAlreadyTaken) {
        expiry?.cancel()
        current = already
        expiry = Task {
            delay(hold)
            current = null
        }
    }

    override fun clearOnLogout() {
        expiry?.cancel()
        expiry = null
        current = null
    }
}
