package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLEmptyValuesRow
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.tiles.DashboardPulseTileSource
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one line for what has no value yet, in a wide window. */
class DashboardEmptyValuesTests : RuleTest() {
    private val none = MetricDataState.Empty(EmptyReason.NoData)
    private fun slot(kind: MetricKind, latest: Double? = null) = DashboardPulseTileSource.Slot(
        layoutKind = kind,
        metric = DashboardMetric(id = kind.rawValue, kind = kind, title = "x", latestValue = latest, secondaryValue = null, unit = "", trend = TrendIndicator.unknown, sparkline = emptyList(), updatedAt = null),
    )

    private val states = mapOf(
        MetricKind.bodyFat to none, MetricKind.vo2Max to MetricDataState.Empty(EmptyReason.OutsideRange(Instant.EPOCH)), MetricKind.weight to MetricDataState.Loading, MetricKind.steps to none,
    )

    @Test
    fun `the line stands from two modules on, never on a phone`() {
        for (width in listOf(320, 440, 508, 615)) assertFalse("$width", HLEmptyValuesRow.stands(width.dp))
        for (width in listOf(616, 712, 1024, 1248)) assertTrue("$width", HLEmptyValuesRow.stands(width.dp))
    }

    @Test
    fun `only what is settled and empty counts as empty`() {
        fun isEmpty(kind: MetricKind, state: MetricDataState?, latest: Double? = null, steps: Double? = null) = DashboardEmptyValues.isEmpty(slot(kind, latest).metric, state, steps)
        assertTrue(isEmpty(MetricKind.bodyFat, none) && isEmpty(MetricKind.vo2Max, states[MetricKind.vo2Max]))
        for (state in listOf(MetricDataState.Loading, MetricDataState.Unknown, null)) assertFalse(isEmpty(MetricKind.weight, state))
        assertTrue(isEmpty(MetricKind.steps, none) && !isEmpty(MetricKind.steps, none, steps = 812.0))
        assertTrue(isEmpty(MetricKind.sleep, none) && !isEmpty(MetricKind.sleep, none, latest = 7.2))
    }

    @Test
    fun `with the line the empty tiles leave the grid, and it names each once`() {
        val slots = listOf(slot(MetricKind.vo2Max), slot(MetricKind.weight, 72.0), slot(MetricKind.bodyFat), slot(MetricKind.vo2Max))
        assertEquals(slots, DashboardEmptyValues.standing(slots, states, isSummedUp = false))
        assertEquals(listOf(MetricKind.weight), DashboardEmptyValues.standing(slots, states, isSummedUp = true).map { it.metric.kind })
        assertEquals(listOf(MetricKind.vo2Max, MetricKind.bodyFat), DashboardEmptyValues.missing(slots, states))
    }

    @Test
    fun `the names read as one phrase, and a long one counts the rest`() {
        val more: (Int) -> String = { "$it weitere" }
        fun phrase(vararg names: String) = HLEmptyValuesRow.phrase(names.toList(), Locale.GERMANY, more)
        assertEquals("Körperfett und VO₂max", phrase("Körperfett", "VO₂max", "Körperfett"))
        assertEquals("Puls", phrase("Puls"))
        assertEquals("M1, M2, M3 und M4", phrase("M1", "M2", "M3", "M4"))
        assertEquals("M1, M2, M3 und 2 weitere", phrase("M1", "M2", "M3", "M4", "M5"))
    }
}
