package dev.healthlog.android.screens.sharing

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ReportLeafDisplay
import dev.healthlog.android.models.ServerCapabilities
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.settings.SettingsWorld
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.util.decodeJSON
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `ReportPartNamesTests.swift` and `ReportLeafDisplayTests.swift`: a part of the report is never hidden, because it would be shared all the same. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportPartNamesTests {
    private fun share(json: String): ServerCapabilities.Share = decodeJSON<ServerCapabilities>("""{"share":$json}""".toByteArray()).share
    private fun label(leaf: String, labels: Map<String, String> = emptyMap()) = ReportLeafDisplay.label(leaf, labels)

    @Test
    fun `the example of the server has a name for every part and group`() {
        val share = decodeJSON<ServerCapabilities>(checkNotNull(javaClass.getResourceAsStream("/contract/meta-capabilities.get-de.json")).readBytes()).share
        assertEquals(146, share.leaves.size)
        assertEquals(share.leaves.toSet(), share.labels.keys)
        assertEquals("Medikamentenliste", share.labels["MEDICATION_LIST"])
        assertEquals(14, share.groupDescriptors.count { it.label != null })
        assertEquals(146, share.groupDescriptors.sumOf { it.leaves.size })
        assertEquals("only the server names it", "Operationen und Eingriffe", label("SURGICAL_HISTORY", share.labels))
        assertNotEquals(label("BLOOD_PRESSURE_SYS"), label("BLOOD_PRESSURE_DIA"))
        assertEquals(emptyList<String>(), share.leaves.map { label(it, share.labels) }.filter { "_" in it || it.startsWith("report.leaf") })
    }

    @Test
    fun `the own name comes first, then the one of the server, then the id as words`() {
        val labels = mapOf("WEIGHT" to "Server weight", "NEW_PART" to "Neuer Teil")
        assertEquals(MetricKind.weight.displayName, label("WEIGHT", labels))
        assertEquals("Neuer Teil", label("NEW_PART", labels))
        assertEquals("New part", label("NEW_PART"))
        assertEquals("Single", label("SINGLE"))
    }

    @Test
    fun `a missing, empty or broken name costs that name, never the page`() {
        val broken = listOf(
            "", ""","labels":null""", ""","labels":{}""", ""","labels":[]""", ""","labels":"x"""", ""","labels":{"NEW_PART":7}""", ""","labels":{"NEW_PART":"  "}""", ""","labels":{"NEW_PART":null}""",
        )
        for (labels in broken) {
            val share = share("""{"selectionVersion":2,"groups":[{"id":"vitals","label":3,"leaves":["NEW_PART"]}],"leaves":["NEW_PART"]$labels}""")
            assertEquals(labels, listOf("NEW_PART"), share.leaves)
            assertEquals(labels, listOf(listOf("NEW_PART")), share.groupDescriptors.map { it.leaves })
            assertNull(share.groupDescriptors.first().label)
            assertEquals(labels, "New part", label("NEW_PART", share.labels))
        }
        assertEquals(mapOf("B" to "Beta"), share("""{"selectionVersion":2,"leaves":["A","B"],"labels":{"A":1,"B":"Beta"}}""").labels)
    }

    private fun store(profile: String): ReportSelectionStore = runBlocking {
        val container = SettingsWorld(
            SettingsWorld.account + mapOf(
                "GET /api/meta/capabilities" to """{"share":{"selectionVersion":2,"groups":[],"leaves":["WEIGHT","NEW_PART"],"labels":{"NEW_PART":"Neuer Teil"}}}""",
                "GET /api/auth/me/report-selection" to """{"profile":$profile}""",
            ),
        ).container
        SharingSelection.profile(container).apply { loadIfNeeded() }
    }

    @Test
    fun `a new part is offered by name and never picked beforehand`() {
        val first = store("null")
        assertEquals(listOf("WEIGHT", "NEW_PART"), first.vocabulary)
        assertEquals("Neuer Teil", first.labels["NEW_PART"])
        assertTrue(first.chosen.isEmpty())
    }

    @Test
    fun `a part the server took away is named when it goes`() {
        val saved = store("""{"v":2,"leaves":["WEIGHT","OLD_PART"],"format":"pdf","rangeDays":90,"includeCharts":true}""")
        assertEquals(listOf("WEIGHT"), saved.chosen.toList())
        assertEquals(listOf("OLD_PART"), saved.droppedLeaves)
        assertTrue(UnifiedSharingCopy.noticeText(checkNotNull(saved.notice), saved).endsWith("\nOld part"))
    }
}
