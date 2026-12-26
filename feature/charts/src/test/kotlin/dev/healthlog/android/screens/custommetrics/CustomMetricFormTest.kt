package dev.healthlog.android.screens.custommetrics

import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.screens.MeasurementsWorld
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.stores.customMetricsStore
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two forms of an own metric: what nobody touched goes back as it is stored. */
class CustomMetricFormTest : ScreensTest() {
    private val world = lazy { MeasurementsWorld() }
    private val store get() = world.value.container.customMetricsStore
    private val metric = CustomMetricDTO(id = "grip", name = "Griffkraft", unit = "kg", targetLow = 40.123456789, decimals = 0)
    private val entry = CustomMetricEntryDTO("e1", "grip", 7.5, "lb", "2026-11-29T17:00:00.123Z", note = "links")

    @Test
    fun `an untouched value and time go back digit for digit`() = runBlocking {
        val state = CustomMetricEntryState(store, metric, entry)
        assertEquals("the field shows the decimals of the metric", "8", state.valueText)
        assertEquals("the unit it was logged with", "lb", state.unit)
        assertFalse(state.isDirty)
        state.note = "rechts"
        assertTrue(state.save())
        val sent = world.value.writes.single()
        assertTrue(sent, "\"value\":7.5" in sent && "2026-11-29T17:00:00.123Z" in sent && "rechts" in sent)
    }

    @Test
    fun `a new value needs a number, and one in the future keeps its time`() {
        val state = CustomMetricEntryState(store, metric, null)
        assertFalse(state.canSave)
        state.valueText = "-3,5"
        assertEquals(-3.5, state.value!!, 0.0)
        assertEquals("kg", state.unit)
        val later = entry.copy(measuredAt = "2027-02-01T08:00:00Z")
        assertEquals(Instant.parse("2027-02-01T08:00:00Z"), CustomMetricEntryState(store, metric, later).measuredAtBound)
    }

    @Test
    fun `an untouched bound keeps its digits, an emptied one is cleared`() = runBlocking {
        val state = CustomMetricEditorState(store, metric.copy(targetHigh = 60.0))
        state.fields = state.fields.copy(name = "Griffkraft rechts", targetHigh = "")
        assertTrue(state.save())
        val sent = world.value.writes.single()
        assertTrue(sent, "40.123456789" in sent && "\"targetHigh\":null" in sent)
    }

    @Test
    fun `a range the wrong way round, a text for a number and a name in use are said under the form`() = runBlocking {
        val state = CustomMetricEditorState(store, null)
        assertFalse(state.canSave)
        state.fields = state.fields.copy(name = "A", unit = "kg", targetLow = "60", targetHigh = "40")
        assertFalse(state.save())
        assertNotNull(state.inlineError)
        state.fields = state.fields.copy(targetLow = "vier")
        assertFalse(state.save())
        assertTrue("nothing was sent", world.value.writes.isEmpty())
        state.fields = state.fields.copy(targetLow = "")
        world.value.writeStatus = 409
        assertFalse(state.save())
        assertEquals(dev.healthlog.android.util.localized("customMetric.duplicate.error"), state.inlineError)
    }
}
