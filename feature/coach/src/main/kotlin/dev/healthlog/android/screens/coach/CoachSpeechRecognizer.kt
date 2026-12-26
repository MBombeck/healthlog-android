package dev.healthlog.android.screens.coach

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import dev.healthlog.android.util.AppLanguage

/** Turns speech into words on the phone. */
interface CoachSpeechRecognizing {
    /** Whether the phone can do it at all without a server. */
    val supportsOnDeviceRecognition: Boolean
    val isReadyForOnDeviceRecognition: Boolean
    val isAuthorized: Boolean
    suspend fun requestAuthorization(): Boolean

    /** [onTranscription] gets everything said so far, each time anew. [onFinish] comes once, with what went wrong. */
    fun start(onTranscription: (String) -> Unit, onFinish: (CoachSpeechError?) -> Unit)
    fun stop()
}

class CoachSpeechError(val hint: CoachDictationHint) : Exception(hint.name)

/** The recognizer on the phone and no other: what is said never goes to a server of whoever made the phone. */
class CoachSpeechRecognizer(private val context: Context, private val askForPermission: suspend (String) -> Boolean) : CoachSpeechRecognizing {
    private var recognizer: SpeechRecognizer? = null

    override val supportsOnDeviceRecognition: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    override val isReadyForOnDeviceRecognition: Boolean get() = supportsOnDeviceRecognition

    override val isAuthorized: Boolean
        get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override suspend fun requestAuthorization(): Boolean = isAuthorized || askForPermission(Manifest.permission.RECORD_AUDIO)

    override fun start(onTranscription: (String) -> Unit, onFinish: (CoachSpeechError?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !supportsOnDeviceRecognition) throw CoachSpeechError(CoachDictationHint.unavailable)
        listen(onTranscription, onFinish)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun listen(onTranscription: (String) -> Unit, onFinish: (CoachSpeechError?) -> Unit) {
        val wanted = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.current.formattingLocale.toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
            setRecognitionListener(Listener(onTranscription, onFinish))
            startListening(wanted)
        }
    }

    override fun stop() {
        recognizer?.destroy()
        recognizer = null
    }

    private class Listener(private val onTranscription: (String) -> Unit, private val onFinish: (CoachSpeechError?) -> Unit) : RecognitionListener {
        private fun words(results: Bundle?): String? = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.ifBlank { null }

        override fun onPartialResults(partialResults: Bundle?) {
            words(partialResults)?.let(onTranscription)
        }

        override fun onResults(results: Bundle?) {
            words(results)?.let(onTranscription)
            onFinish(null)
        }

        override fun onError(error: Int) = onFinish(hint(forError = error)?.let(::CoachSpeechError))

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        /** Nobody said a word: it ends quietly. iOS says there that it could not start. */
        fun hint(forError: Int): CoachDictationHint? = when (forError) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
            SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> CoachDictationHint.micBusy
            ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> CoachDictationHint.unavailable
            else -> CoachDictationHint.startFailed
        }

        // SpeechRecognizer names them from API 31 on.
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}

// inlined: requestRecordPermission, requestSpeechAuthorization, makeRecordPermissionHandler, makeSpeechAuthorizationHandler: one permission here, asked for by the page
// inlined: makeResultHandler, CoachSpeechStartError: Listener, CoachSpeechError
// omitted: audioEngine, makeTapBlock, configureAudioSession, deactivateAudioSession: the recognizer of Android opens and closes the microphone itself
// inlined: invalidInputFormat, recognizerNotReady: the error codes of SpeechRecognizer
