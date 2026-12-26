package dev.healthlog.android.screens.coach

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** The microphone of the coach: what is said joins what is already typed. */
class CoachDictationModel(private val recognizer: CoachSpeechRecognizing) {
    enum class Availability {
        available,

        /** Nothing on this phone turns speech into words without a server. There is no microphone then. */
        unsupported,

        /** The permission was refused. */
        denied,
    }

    enum class Phase { idle, starting, recording }

    var availability by mutableStateOf(if (recognizer.supportsOnDeviceRecognition) Availability.available else Availability.unsupported)
        private set
    var phase by mutableStateOf(Phase.idle)
        private set

    /** Why the last tap did nothing. */
    var hint: CoachDictationHint? by mutableStateOf(null)
        private set

    private var receivedText = false

    val isRecording: Boolean get() = phase == Phase.recording
    val isActive: Boolean get() = phase != Phase.idle
    val isAuthorized: Boolean get() = recognizer.isAuthorized

    fun toggle(draft: () -> String, onChange: (String) -> Unit) {
        if (isActive) {
            stop()
        } else {
            beginStarting()
            Task { run(draft, onChange) }
        }
    }

    fun stop() {
        if (!isActive) return
        phase = Phase.idle
        recognizer.stop()
    }

    fun clearHint() {
        hint = null
    }

    suspend fun start(draft: () -> String, onChange: (String) -> Unit) {
        beginStarting()
        run(draft, onChange)
    }

    private fun beginStarting() {
        hint = null
        phase = Phase.starting
    }

    private suspend fun run(draft: () -> String, onChange: (String) -> Unit) {
        // Asked again at the tap: the words of the language can be missing although the phone could do it.
        if (phase != Phase.starting) return
        if (!recognizer.isReadyForOnDeviceRecognition) return fail(CoachDictationHint.unavailable)
        if (!recognizer.requestAuthorization()) {
            phase = Phase.idle
            availability = Availability.denied
            return
        }
        // Stopped while the question was up.
        if (phase != Phase.starting) return
        availability = Availability.available
        val before = draft()
        receivedText = false
        try {
            recognizer.start(onTranscription = { if (isActive) { receivedText = true; onChange(joined(before, it)) } }, onFinish = ::finish)
            phase = Phase.recording
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            recognizer.stop()
            fail((error as? CoachSpeechError)?.hint ?: CoachDictationHint.startFailed)
        }
    }

    private fun finish(error: CoachSpeechError?) {
        // Stopped by hand, the end of it is no news.
        if (!isActive) return
        phase = Phase.idle
        recognizer.stop()
        if (error != null && !receivedText) fail(error.hint)
    }

    private fun fail(reason: CoachDictationHint) {
        phase = Phase.idle
        hint = reason
        HLLog.ui.warning("Coach dictation did not start: ${reason.name}")
    }

    companion object {
        fun joined(before: String, said: String): String = before + (if (before.isEmpty() || before.endsWith(' ')) "" else " ") + said

        fun glyph(model: CoachDictationModel): String = when {
            model.isRecording -> "waveform"
            model.availability == Availability.denied -> "mic.slash.fill"
            else -> "mic.fill"
        }
    }
}

enum class CoachDictationHint {
    unavailable, startFailed, micBusy;

    val text: String
        get() = when (this) {
            unavailable -> localized("coach.dictation.hint.unavailable")
            startFailed -> localized("coach.dictation.hint.startFailed")
            micBusy -> localized("coach.dictation.hint.micBusy")
        }
}

// inlined: apply, baselineText: joined
// inlined: logName: the name of the case
// inlined: makeRecognizer: rememberCoachSpeechRecognizer
// inlined: hint(forStartError:): CoachSpeechError.hint
// omitted: isTapFormatValid: the recognizer of Android opens the microphone itself
