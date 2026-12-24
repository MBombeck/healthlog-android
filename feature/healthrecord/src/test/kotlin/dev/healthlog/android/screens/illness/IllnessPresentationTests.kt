package dev.healthlog.android.screens.illness

import dev.healthlog.android.models.illness.IllnessCorrelationValue
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.models.illness.IllnessVitalReturn
import dev.healthlog.android.screens.HealthRecordTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** `IllnessPresentationTests.swift`. That a deletion asks first is the design system's. */
@Config(sdk = [36], qualifiers = "de-rDE")
class IllnessPresentationTests : HealthRecordTest() {
    private fun episode(id: String, parent: String? = null, resolved: Boolean = false) = IllnessEpisodeDTO(
        id = id, label = id, type = IllnessType.infection, lifecycle = if (parent == null) IllnessLifecycle.acute else IllnessLifecycle.flare,
        onsetAt = "2026-06-01T08:00:00Z", resolvedAt = if (resolved) "2026-06-03T08:00:00Z" else null, parentConditionId = parent, note = null,
        createdAt = "2026-06-01T08:00:00Z", updatedAt = "2026-06-01T08:00:00Z",
    )

    private fun value(returns: List<IllnessVitalReturn> = emptyList(), gap: Double? = null) = IllnessCorrelationValue(
        episodeId = "episode", preOnset = emptyList(), nadir = emptyList(), returns = returns, recoveryGapDays = gap, feltBetterDay = null, gapDriverType = null,
        redFlags = emptyList(), sleepContext = null,
    )

    @Test
    fun `a child stands under its parent, one without it or in another state on its own`() {
        val input = listOf(
            episode("nested", parent = "parent"), episode("orphan", parent = "missing"), episode("parent"), episode("cross-status", parent = "resolved-parent"),
            episode("resolved-child", parent = "resolved-parent", resolved = true), episode("resolved-parent", resolved = true),
        )
        val groups = IllnessPresentation.groupEpisodes(input)
        assertEquals(listOf("orphan", "parent", "cross-status", "resolved-parent"), groups.map { it.parent.id })
        assertEquals(listOf("nested"), groups.first { it.parent.id == "parent" }.children.map { it.id })
        assertEquals(listOf("resolved-child"), groups.first { it.parent.id == "resolved-parent" }.children.map { it.id })
        assertEquals("none is lost", input.map { it.id }.sorted(), groups.flatMap { group -> listOf(group.parent.id) + group.children.map { it.id } }.sorted())
    }

    @Test
    fun `the grades of a day are said in plain words`() {
        val words = listOf("Voll belastbar", "Leicht eingeschränkt", "Überwiegend ruhend", "Bettlägerig", null)
        assertEquals(words, (0..4).map { IllnessPresentation.impactLabel(it) })
    }

    @Test
    fun `settled only when every block of findings is empty`() {
        assertTrue(IllnessPresentation.isSettled(value()))
        assertFalse(IllnessPresentation.isSettled(value(returns = listOf(IllnessVitalReturn(type = "HRV", returnedDay = "2026-06-03", gapDays = 1.0)))))
        assertFalse(IllnessPresentation.isSettled(value(gap = 0.0)))
    }

    @Test
    fun `the span of a row runs from its first day to its last`() {
        assertNull(episode("a").resolvedAt)
        assertTrue(IllnessEpisodeRowContent.span(episode("a", resolved = true)).contains("2026"))
    }
}
