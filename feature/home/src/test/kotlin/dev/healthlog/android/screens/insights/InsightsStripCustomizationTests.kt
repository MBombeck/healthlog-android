package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.InsightsLayoutTile
import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.reordering
import dev.healthlog.android.models.stripCustomizableTiles
import dev.healthlog.android.models.togglingVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsStripCustomizationTests {
    private val all = MetricKind.entries.toSet()
    private val overview = InsightsTabSelection.Overview
    private val weight = InsightsTabSelection.Metric(MetricKind.weight)
    private val pulse = InsightsTabSelection.Metric(MetricKind.pulse)

    private fun ordered(layout: InsightsLayout) = InsightsTabSelection.ordered(layout, availableKinds = all)

    @Test
    fun `a new order of the layout is the order of the strip`() {
        val reordered = layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse).reordering(listOf(InsightsLayoutTileId.overview, InsightsLayoutTileId.pulse, InsightsLayoutTileId.weight))
        assertEquals(listOf(overview, pulse, weight), ordered(reordered))
    }

    @Test
    fun `a hidden metric leaves the strip and the pager`() {
        val hidden = layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse).togglingVisibility(forId = InsightsLayoutTileId.weight)
        assertEquals(listOf(overview, pulse), ordered(hidden))
    }

    @Test
    fun `the overview is always first, whatever the layout says`() {
        val stale = InsightsLayout(
            listOf(
                InsightsLayoutTile(InsightsLayoutTileId.weight, visible = true, order = 0),
                InsightsLayoutTile(InsightsLayoutTileId.pulse, visible = true, order = 1),
                InsightsLayoutTile(InsightsLayoutTileId.overview, visible = true, order = 2),
            ),
        )
        assertEquals(overview, ordered(stale).first())
        assertEquals(overview, ordered(layout(InsightsLayoutTileId.weight).togglingVisibility(forId = InsightsLayoutTileId.overview)).first())
    }

    @Test
    fun `the overview is no row of the customisation, and the others keep their order`() {
        val rows = layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse, InsightsLayoutTileId.sleep).stripCustomizableTiles.map { it.id }
        assertEquals(listOf(InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse, InsightsLayoutTileId.sleep), rows)
    }

    @Test
    fun `a metric that joins stands last`() {
        val order = ordered(layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse, InsightsLayoutTileId.bmi))
        assertEquals(InsightsTabSelection.Metric(MetricKind.bmi), order.last())
    }

    @Test
    fun `without a reading there is no page, whatever the layout says`() {
        val order = InsightsTabSelection.ordered(layout(InsightsLayoutTileId.weight, InsightsLayoutTileId.pulse), availableKinds = setOf(MetricKind.pulse))
        assertFalse(weight in order)
        assertTrue(pulse in order)
    }
}

internal fun layout(vararg slugs: String): InsightsLayout =
    InsightsLayout((listOf(InsightsLayoutTileId.overview) + slugs).mapIndexed { index, slug -> InsightsLayoutTile(slug, visible = true, order = index) })
