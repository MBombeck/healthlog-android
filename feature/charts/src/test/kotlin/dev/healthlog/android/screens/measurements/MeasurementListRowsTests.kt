package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasurementListRowsTests {
    private fun row(id: String, note: String? = null, value: Double = 80.0) = Measurement(id, MetricKind.weight, Instant.EPOCH, MeasurementValue.Scalar(value), note)
    private fun List<Measurement>.ids() = map { it.id }

    @Test
    fun `an edit and a deletion reach the page of the source as well`() {
        val rows = MeasurementListRows(listOf(row("a"), row("b")), sourceFiltered = listOf(row("a")))
        val edited = rows.apply(row("a", note = "after", value = 79.0))
        assertEquals("after", edited.measurements.first().note)
        assertEquals("after", edited.sourceFiltered?.single()?.note)
        assertEquals(listOf("b"), rows.remove(setOf("a")).measurements.ids())
        assertEquals(emptyList<Measurement>(), rows.remove(setOf("a")).sourceFiltered)
        assertNull(MeasurementListRows(listOf(row("a")), null).remove(setOf("a")).sourceFiltered)
    }
}
