package dev.healthlog.android.screens.measure

import dev.healthlog.android.models.MetricKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasureRecentKindsTests {
    @Test
    fun `the kinds remembered are the newest first, each once, up to the limit`() {
        val allowed = listOf(MetricKind.bloodPressure, MetricKind.weight, MetricKind.glucose, MetricKind.pulse)
        var raw = ""
        fun push(kind: MetricKind): List<MetricKind> {
            raw = MeasureRecentKinds.push(kind, raw, allowed, limit = 3)
            return MeasureRecentKinds.parse(raw, allowed)
        }
        push(MetricKind.weight)
        push(MetricKind.bloodPressure)
        assertEquals(listOf(MetricKind.glucose, MetricKind.bloodPressure, MetricKind.weight), push(MetricKind.glucose))
        assertEquals(listOf(MetricKind.weight, MetricKind.glucose, MetricKind.bloodPressure), push(MetricKind.weight))
        assertEquals(listOf(MetricKind.pulse, MetricKind.weight, MetricKind.glucose), push(MetricKind.pulse))
        assertEquals(listOf(MetricKind.weight, MetricKind.glucose), MeasureRecentKinds.parse("weight,garbage,sleep,glucose", allowed))
        assertTrue(MeasureRecentKinds.parse("", allowed).isEmpty())
    }
}
