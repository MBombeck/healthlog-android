package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The past of one check-up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VorsorgeDetailModelTests {
    @get:Rule
    val words = AppWords()

    private val asked = mutableListOf<Any>()

    private fun model(type: String?, readings: List<Double> = emptyList(), error: Exception? = null) = VorsorgeDetailModel(
        reminder(type),
        recent = { kind, _ ->
            asked += kind
            error?.let { throw it }
            readings.mapIndexed { index, value -> Measurement("m$index", kind, Instant.ofEpochSecond(1_000_000L - index), MeasurementValue.Scalar(value)) }
        },
        screenings = { instrument ->
            asked += instrument
            listOf("12" to "28", "6" to "14").map { (score, day) ->
                hlJson.decodeFromString<MentalHealthAssessmentDTO>(
                    """{"id":"a$day","instrument":"PHQ9","locale":"de","version":"standard","totalScore":$score,"severityBand":"mild","item9Flagged":false,
                    "crisisShownAt":null,"takenAt":"2026-06-${day}T08:00:00.000Z","createdAt":"2026-06-${day}T08:00:00.000Z"}""",
                )
            }
        },
    )

    @Test
    fun `a metric is drawn on an axis of its own values`() = runTest {
        val model = model("WEIGHT", listOf(81.0, 80.0)).also { it.load() }
        assertEquals(listOf(80.0, 81.0), model.points.map { it.value })
        assertNull(model.yDomain)
        assertFalse(model.isLoading)
    }

    @Test
    fun `a read that fails is no line and no error of the sheet`() = runTest {
        val model = model("WEIGHT", error = HLError.Offline).also { it.load() }
        assertTrue(model.points.isEmpty() && !model.isLoading)
    }

    @Test
    fun `a questionnaire is drawn on its whole scale`() = runTest {
        val model = model("PHQ9_SCORE").also { it.load() }
        assertEquals(listOf(6.0, 12.0), model.points.map { it.value })
        assertEquals(0.0..27.0, model.yDomain)
        assertEquals(2, model.screeningRows.size)
        assertEquals(listOf<Any>(MentalHealthInstrument.phq9), asked)
    }

    @Test
    fun `a text of one's own asks for nothing`() = runTest {
        val model = model(null).also { it.load() }
        assertTrue(model.points.isEmpty() && model.yDomain == null && asked.isEmpty())
    }

    @Test
    fun `ketones have their history, though no form takes one`() = runTest {
        val model = model("BLOOD_KETONES", listOf(0.6, 0.4)).also { it.load() }
        assertEquals(listOf<Any>(MetricKind.bloodKetones), asked)
        assertEquals(listOf(0.4, 0.6), model.points.map { it.value })
        assertEquals(2, model.metricMeasurements.size)
    }
}
