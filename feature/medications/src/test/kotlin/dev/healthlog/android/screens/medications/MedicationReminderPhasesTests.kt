package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.MedicationPhaseConfig
import dev.healthlog.android.models.MedicationPhaseConfig.Mode
import dev.healthlog.android.models.MedicationPhaseConfig.Setting
import dev.healthlog.android.models.MedicationPhaseConfigRefusal
import dev.healthlog.android.models.MedicationReminderPhase
import dev.healthlog.android.repositories.MedicationPhaseConfigProviding
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The four phases of a reminder: the wire, a refusal and the draft of the sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationReminderPhasesTests {
    @get:Rule
    val words = AppWords()

    private class Provider(var stored: MedicationPhaseConfig, val refusal: Exception? = null) : MedicationPhaseConfigProviding {
        override suspend fun phaseConfig(medicationID: String) = refusal?.takeIf { it is HLError.Offline }?.let { throw it } ?: stored
        override suspend fun savePhaseConfig(config: MedicationPhaseConfig, medicationID: String): MedicationPhaseConfig {
            refusal?.let { throw it }
            return config.also { stored = it }
        }
        override suspend fun resetPhaseConfig(medicationID: String) = Unit
    }

    private fun read(json: String) = hlJson.decodeFromString<MedicationPhaseConfig>(json)

    @Test
    fun `a stored one is read, a partial one falls back to the standard`() {
        val stored = read("""{"id":"pc","greenValue":45,"greenMode":"MINUTES","yellowValue":20,"yellowMode":"PERCENT","orangeValue":10,"orangeMode":"MINUTES","redValue":300,"redMode":"MINUTES"}""")
        assertEquals(MedicationPhaseConfig(Setting(45), Setting(20, Mode.percent), Setting(10), Setting(300)), stored)
        assertEquals(MedicationPhaseConfig.defaults, read("{}"))
        val partial = read("""{"redValue":120,"greenMode":"HOURS","yellowValue":"x"}""")
        assertEquals(Triple(120, Mode.minutes, 30), Triple(partial.missed.value, partial.due.mode, partial.stillDue.value))
    }

    @Test
    fun `the write has the eight fields`() {
        val config = MedicationPhaseConfig.defaults.setting(MedicationReminderPhase.missed, to = Setting(50, Mode.percent))
        val sent = hlJson.encodeToJsonElement(MedicationPhaseConfig.serializer(), config).jsonObject
        assertEquals(listOf("green", "yellow", "orange", "red").flatMap { listOf("${it}Value", "${it}Mode") }.toSet(), sent.keys)
        assertEquals("50" to "\"PERCENT\"", "${sent["redValue"]}" to "${sent["redMode"]}")
    }

    @Test
    fun `a value outside the day is caught before the save`() {
        val config = MedicationPhaseConfig.defaults.setting(MedicationReminderPhase.overdue, Setting(1441)).setting(MedicationReminderPhase.due, Setting(-1))
        assertEquals(listOf(MedicationReminderPhase.due, MedicationReminderPhase.overdue), config.phasesOutOfRange)
    }

    @Test
    fun `a refusal names the phase and the range`() {
        val refusal = MedicationPhaseConfigRefusal(listOf(MedicationPhaseConfigRefusal.Issue("redValue", maximum = 1440.0)))
        assertEquals(listOf(MedicationReminderPhase.missed) to 0..1440, refusal.phases to refusal.allowedRange(MedicationReminderPhase.missed))
        assertTrue(refusal.sentence, "1440" in refusal.sentence.replace(",", "") && MedicationReminderPhase.missed.title in refusal.sentence)
        assertEquals(5..1440, MedicationPhaseConfigRefusal(listOf(MedicationPhaseConfigRefusal.Issue("greenValue", minimum = 5.0))).allowedRange(MedicationReminderPhase.due))
        assertTrue(MedicationPhaseConfigRefusal(emptyList()).let { it.phases.isEmpty() && it.sentence.isNotEmpty() })
    }

    @Test
    fun `the standard only fills the draft, an empty field blocks the save`() = runTest {
        val stored = MedicationPhaseConfig.defaults.setting(MedicationReminderPhase.missed, Setting(600))
        val provider = Provider(stored)
        val model = MedicationPhaseConfigModel("m", provider)
        model.load()
        assertEquals(stored, model.draft)
        model.resetToDefaults()
        assertTrue(model.isDirty && model.draft == MedicationPhaseConfig.defaults && provider.stored == stored)
        model.setValue(null, MedicationReminderPhase.due)
        assertFalse(model.canSave)
        model.setValue(15.0, MedicationReminderPhase.due)
        assertTrue(model.canSave && model.save())
        assertEquals(15, provider.stored.due.value)
    }

    @Test
    fun `a refused save keeps the draft and says the range`() = runTest {
        val refusal = MedicationPhaseConfigRefusal(listOf(MedicationPhaseConfigRefusal.Issue("redValue", maximum = 1440.0)))
        val model = MedicationPhaseConfigModel("m", Provider(MedicationPhaseConfig.defaults, refusal))
        model.load()
        model.setValue(90.0, MedicationReminderPhase.missed)
        assertFalse(model.save())
        assertEquals(90 to refusal.sentence, model.draft.missed.value to model.saveError)
    }

    @Test
    fun `without a connection the sheet says that it could not be read`() = runTest {
        val model = MedicationPhaseConfigModel("m", Provider(MedicationPhaseConfig.defaults, HLError.Offline))
        model.load()
        assertEquals(MedicationPhaseConfigModel.LoadState.failed, model.state)
        assertFalse(model.canSave)
    }
}
