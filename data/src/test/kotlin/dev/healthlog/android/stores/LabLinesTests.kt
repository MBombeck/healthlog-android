package dev.healthlog.android.stores

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TimelineLabMarker
import dev.healthlog.android.models.TimelineLabRead
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `LabLinesTests.swift`: the lab value under a chart. */
class LabLinesTests {
    private val hba1c = "lab:bm_hba1c"
    private val read = hlJson.decodeFromString<TimelineLabRead>(
        """{"availableLabs":[{"key":"lab:bm_tsh","biomarkerId":"bm_tsh","name":"TSH","unit":"mU/L","panel":"Schilddrüse"},{"key":"lab:bm_hba1c","biomarkerId":"bm_hba1c","name":"HbA1c","unit":"%","panel":"Diabetes"},
           {"key":"lab:bm_crp","biomarkerId":"bm_crp","name":"CRP","unit":"mg/L"},{"key":"lab:bm_glucose","biomarkerId":"bm_glucose","name":"Glukose","unit":"mg/dL","panel":"Diabetes"}],
           "labSeries":[{"key":"lab:bm_hba1c","biomarkerId":"bm_hba1c","name":"HbA1c","unit":"%","points":[{"date":"2026-10-02","value":6.1}]}]}""",
    )
    private val preference = ChartLabOverlayPreference(InMemoryUserDefaults())

    @Test
    fun `without a chosen value nothing is asked`() = runTest {
        var asked = 0
        val model = ChartLabOverlayModel(MetricKind.weight, preference) { _, _, _ -> read.also { asked += 1 } }
        model.load(days = 30)
        assertEquals(ChartLabOverlayModel.Phase.Idle, model.phase)
        assertEquals(0, asked)
    }

    @Test
    fun `a chosen value brings its readings and the choice, and is remembered for its metric`() = runTest {
        val keys = mutableListOf<String?>()
        val model = ChartLabOverlayModel(MetricKind.weight, preference) { _, _, key -> read.also { keys += key } }
        model.select(hba1c)
        model.load(days = 90)
        assertEquals("HbA1c", (model.phase as ChartLabOverlayModel.Phase.Loaded).series.name)
        assertEquals(ChartLabOverlayModel.Choices.Loaded(read.availableLabs), model.choices)
        assertEquals(listOf<String?>(hba1c), keys)
        assertEquals(hba1c, preference.markerKey(MetricKind.weight))
        assertNull(preference.markerKey(MetricKind.bloodPressure))
        val reopened = ChartLabOverlayModel(MetricKind.weight, preference) { _, _, _ -> read }
        assertEquals(hba1c, reopened.selectedKey)
        reopened.select(null)
        assertNull(preference.markerKey(MetricKind.weight))
        assertEquals(ChartLabOverlayModel.Phase.Idle, reopened.phase)
    }

    @Test
    fun `a deleted value shows nothing and says nothing`() = runTest {
        preference.setMarkerKey("lab:bm_gone", MetricKind.pulse)
        val model = ChartLabOverlayModel(MetricKind.pulse, preference) { _, _, _ -> read }
        model.load(days = 30)
        assertEquals(ChartLabOverlayModel.Phase.Missing, model.phase)
        assertFalse(model.isRefused)
    }

    @Test
    fun `a closed timeline hides the choice, any other failure offers to try again`() = runTest {
        val answers = listOf(
            HLError.ModuleDisabled("timeline") to true, HLError.Server(403, "sharing.client.access.denied", "") to true,
            HLError.Server(404, null, "") to true, HLError.Server(500, null, "") to false,
        )
        for ((error, refused) in answers) {
            preference.setMarkerKey(hba1c, MetricKind.weight)
            val model = ChartLabOverlayModel(MetricKind.weight, preference) { _, _, _ -> throw error }
            model.load(days = 30)
            assertEquals("$error", refused, model.isRefused)
            assertEquals(if (refused) ChartLabOverlayModel.Phase.Idle else ChartLabOverlayModel.Phase.Failed, model.phase)
        }
        val choices = ChartLabOverlayModel(MetricKind.weight, preference) { _, _, _ -> throw HLError.Server(503, null, "") }
        choices.loadChoices()
        assertEquals(ChartLabOverlayModel.Choices.Failed, choices.choices)
        choices.retryChoices()
        assertEquals(ChartLabOverlayModel.Choices.NotLoaded, choices.choices)
    }

    @Test
    fun `by panel, by name, and those without a panel last`() {
        val groups = ChartLabOverlayModel.groups(read.availableLabs + TimelineLabMarker(key = "lab:x", biomarkerId = "x", name = "Albumin", unit = "g/L", panel = " "))
        assertEquals(listOf("Diabetes", "Schilddrüse", null), groups.map { it.panel })
        assertEquals(listOf("Glukose", "HbA1c"), groups[0].markers.map { it.name })
        assertEquals(listOf("Albumin", "CRP"), groups[2].markers.map { it.name })
    }

    @Test
    fun `the window is whole days up to today and never longer than the server takes`() {
        val calendar = Calendar(ZoneId.of("Europe/Berlin"))
        val now = Instant.parse("2026-12-24T23:30:00Z")
        assertEquals("2026-11-26" to "2026-12-25", ChartLabOverlayModel.labWindow(days = 30, now = now, calendar = calendar))
        assertEquals("2026-12-25" to "2026-12-25", ChartLabOverlayModel.labWindow(days = 0, now = now, calendar = calendar))
        assertTrue(ChartLabOverlayModel.labWindow(days = 99_999, now = now, calendar = calendar).first > "2011-12-20")
    }
}
