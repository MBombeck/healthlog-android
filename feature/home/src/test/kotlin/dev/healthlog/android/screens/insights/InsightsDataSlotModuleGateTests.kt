package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.screens.insights.sub.InsightsOverviewDataSlot
import dev.healthlog.android.screens.insights.sub.InsightsOverviewGate
import dev.healthlog.android.stores.ModuleGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The module "AI analysis" owns the text of a model and none of the figures. */
class InsightsDataSlotModuleGateTests {
    private fun shown(vararg modules: Pair<String, Boolean>): Set<InsightsOverviewDataSlot> {
        val gate = ModuleGate(modules = mapOf(*modules).ifEmpty { null })
        return InsightsOverviewDataSlot.entries.filter { InsightsOverviewGate.isVisible(it, gate) }.toSet()
    }

    @Test
    fun `without the analysis every section with figures stays`() {
        assertEquals(InsightsOverviewDataSlot.entries.toSet(), shown("insights" to false, "coach" to false, "sleep" to true, "labs" to true))
    }

    @Test
    fun `a section goes with the module that owns its figures`() {
        assertEquals(
            InsightsOverviewDataSlot.entries.toSet() - setOf(InsightsOverviewDataSlot.breathing, InsightsOverviewDataSlot.labsChanges),
            shown("insights" to true, "sleep" to false, "labs" to false),
        )
        assertEquals(ModuleKey.sleep, InsightsOverviewDataSlot.breathing.owningModule)
        assertEquals(ModuleKey.labs, InsightsOverviewDataSlot.labsChanges.owningModule)
        assertTrue(InsightsOverviewDataSlot.entries.none { it.owningModule == ModuleKey.insights })
    }

    @Test
    fun `a server that names no modules hides nothing`() {
        assertEquals(InsightsOverviewDataSlot.entries.toSet(), shown())
    }
}
