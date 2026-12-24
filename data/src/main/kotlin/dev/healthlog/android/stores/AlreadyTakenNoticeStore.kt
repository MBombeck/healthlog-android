package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * Doses that waited had been recorded elsewhere. iOS says so with a quiet
 * notification each, which stays until somebody has read it; those come with
 * the reminder package, and until then the shell shows the same two lines. One
 * after the other, each for its own time, and that time runs only while
 * somebody can see it: the connection often comes back with the app in a
 * pocket. What nobody has seen yet outlives the process.
 */
class AlreadyTakenNoticeStore(
    private val defaults: UserDefaults = UserDefaults.standard,
    /** How long one stands. */
    var hold: Duration = 6.seconds,
) : LogoutClearable {
    private var waiting: List<MedicationAlreadyTaken> by mutableStateOf(defaults.stringArray(forKey = defaultsKey).orEmpty().map { parsed(it) })
    val current: MedicationAlreadyTaken?
        get() = waiting.firstOrNull()

    /** The shell is in front of somebody. Turned away and back, a notice gets its whole time again. */
    var isVisible = false
        set(value) {
            field = value
            expiry?.cancel()
            expiry = null
            if (value) begin()
        }
    private var expiry: Job? = null

    fun show(already: MedicationAlreadyTaken) {
        keep(waiting + already)
        begin()
    }

    private fun begin() {
        if (!isVisible || expiry != null || waiting.isEmpty()) return
        expiry = Task {
            delay(hold)
            expiry = null
            keep(waiting.drop(1))
            begin()
        }
    }

    private fun keep(notices: List<MedicationAlreadyTaken>) {
        waiting = notices
        defaults.set(notices.map { "${it.takenAt ?: ""}|${it.source.orEmpty()}" }.ifEmpty { null }, forKey = defaultsKey)
    }

    override fun clearOnLogout() {
        isVisible = false
        keep(emptyList())
    }

    companion object {
        internal const val defaultsKey = "hl.medications.alreadyTakenNotices"

        private fun parsed(line: String): MedicationAlreadyTaken = MedicationAlreadyTaken(
            takenAt = line.substringBefore('|').ifEmpty { null }?.let(Instant::parse), source = line.substringAfter('|').ifEmpty { null },
        )
    }
}
