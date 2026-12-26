package dev.healthlog.android.screens.coach

import android.speech.SpeechRecognizer
import dev.healthlog.android.testing.MainDispatcherRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val DRAFT = "Wie war mein Schlaf"

/** Every way a tap on the microphone can fail ends in a hint with a name, the microphone stays and the draft is left alone. From `CoachDictationFailureTests.swift`. */
class CoachDictationTests {
    @get:Rule
    val main = MainDispatcherRule()

    private class FakeRecognizer(
        override val supportsOnDeviceRecognition: Boolean = true,
        override val isReadyForOnDeviceRecognition: Boolean = true,
        override val isAuthorized: Boolean = true,
        var startError: Exception? = null,
    ) : CoachSpeechRecognizing {
        var starts = 0
        var stops = 0
        lateinit var transcribe: (String) -> Unit
        lateinit var finish: (CoachSpeechError?) -> Unit

        override suspend fun requestAuthorization() = isAuthorized
        override fun start(onTranscription: (String) -> Unit, onFinish: (CoachSpeechError?) -> Unit) {
            starts += 1
            startError?.let { throw it }
            transcribe = onTranscription
            finish = onFinish
        }

        override fun stop() {
            stops += 1
        }
    }

    private var draft = DRAFT

    private fun started(fake: FakeRecognizer) = CoachDictationModel(fake).also { model -> runBlocking { model.start({ draft }) { draft = it } } }

    private fun assertFailed(model: CoachDictationModel, with: CoachDictationHint) {
        assertEquals(with, model.hint)
        assertEquals(CoachDictationModel.Phase.idle, model.phase)
        assertEquals("the microphone stays", CoachDictationModel.Availability.available, model.availability)
        assertEquals(DRAFT, draft)
    }

    @Test
    fun `a recognizer that is not ready is unavailable and is not started`() {
        val fake = FakeRecognizer(isReadyForOnDeviceRecognition = false)
        assertFailed(started(fake), CoachDictationHint.unavailable)
        assertEquals(0, fake.starts)
    }

    @Test
    fun `a microphone somebody else holds says so, and what was half started is torn down`() {
        val fake = FakeRecognizer(startError = CoachSpeechError(CoachDictationHint.micBusy))
        assertFailed(started(fake), CoachDictationHint.micBusy)
        assertEquals(1, fake.stops)
    }

    @Test
    fun `any other error at the start could not start`() = assertFailed(started(FakeRecognizer(startError = IllegalStateException())), CoachDictationHint.startFailed)

    @Test
    fun `an error before a word is a failed start`() {
        val fake = FakeRecognizer()
        val model = started(fake)
        assertTrue(model.isRecording)
        fake.finish(CoachSpeechError(CoachDictationHint.startFailed))
        assertFailed(model, CoachDictationHint.startFailed)
    }

    @Test
    fun `an error after a word ends quietly and keeps the text`() {
        val fake = FakeRecognizer()
        val model = started(fake)
        fake.transcribe("in dieser")
        fake.transcribe("in dieser Woche")
        fake.finish(CoachSpeechError(CoachDictationHint.startFailed))
        assertNull(model.hint)
        assertFalse(model.isActive)
        assertEquals("$DRAFT in dieser Woche", draft)
    }

    @Test
    fun `a refused permission leads to the settings and shows no hint`() {
        val model = started(FakeRecognizer(isAuthorized = false))
        assertEquals(CoachDictationModel.Availability.denied, model.availability)
        assertNull(model.hint)
        assertFalse(model.isActive)
        assertEquals("mic.slash.fill", CoachDictationModel.glyph(model))
    }

    @Test
    fun `stopped by hand nothing more is written, and stopping what never ran is no news`() {
        val fake = FakeRecognizer()
        CoachDictationModel(fake).stop()
        assertEquals(0, fake.stops)
        val model = started(fake)
        model.stop()
        fake.transcribe("too late")
        fake.finish(CoachSpeechError(CoachDictationHint.startFailed))
        assertEquals(DRAFT, draft)
        assertNull(model.hint)
    }

    @Test
    fun `the hint goes with the next attempt`() {
        val fake = FakeRecognizer(startError = IllegalStateException())
        val model = started(fake)
        fake.startError = null
        runBlocking { model.start({ draft }) { draft = it } }
        assertNull(model.hint)
        assertTrue(model.isRecording)
    }

    @Test
    fun `only a phone without a recognizer of its own has no microphone`() {
        assertEquals(CoachDictationModel.Availability.unsupported, CoachDictationModel(FakeRecognizer(supportsOnDeviceRecognition = false)).availability)
        assertEquals(CoachDictationModel.Availability.available, started(FakeRecognizer(isReadyForOnDeviceRecognition = false)).availability)
    }

    @Test
    fun `the codes of Android read as one of the hints, and silence as none`() {
        assertNull(CoachSpeechRecognizer.hint(forError = SpeechRecognizer.ERROR_NO_MATCH))
        assertNull(CoachSpeechRecognizer.hint(forError = SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals(CoachDictationHint.micBusy, CoachSpeechRecognizer.hint(forError = SpeechRecognizer.ERROR_AUDIO))
        assertEquals(CoachDictationHint.unavailable, CoachSpeechRecognizer.hint(forError = 13))
        assertEquals(CoachDictationHint.startFailed, CoachSpeechRecognizer.hint(forError = SpeechRecognizer.ERROR_CLIENT))
    }

    @Test
    fun `what is said joins what is typed with one blank`() {
        assertEquals("a b", CoachDictationModel.joined("a", "b"))
        assertEquals("a b", CoachDictationModel.joined("a ", "b"))
        assertEquals("b", CoachDictationModel.joined("", "b"))
    }
}
