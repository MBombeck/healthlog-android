package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.healthlog.android.designsystem.TabPages
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * What a page of the settings keeps while another tab is in front. On iOS the
 * page stays in its stack with its `@State`; here it leaves the composition.
 */
class SettingsPageStateTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var tab by mutableStateOf("more")

    /** The settings in one tab, nothing in the other. */
    private fun page(route: Any, world: SettingsWorld, steps: ComposeContentTestRule.() -> Unit) {
        assumeTrue("the language and the size of the text change nothing here", variant == CaptureVariant.englishDark)
        drive({ TabPages(listOf("more", "home"), tab) { if (it == "more") world.Stack(route) else Box(Modifier) } }, steps)
    }

    private fun ComposeContentTestRule.until(condition: () -> Boolean) = waitUntil(10_000) {
        waitForIdle()
        condition()
    }

    private fun ComposeContentTestRule.shows(tag: String) = onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeContentTestRule.leaveAndReturn(meanwhile: ComposeContentTestRule.() -> Unit = {}) {
        val left = onAllNodes(hasTestTag("BackButton"))
        tab = "home"
        until { left.fetchSemanticsNodes().isEmpty() }
        meanwhile()
        tab = "more"
        until { left.fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeContentTestRule.typed(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun ComposeContentTestRule.type(tag: String, text: String) {
        until { shows(tag) }
        onNodeWithTag(tag).performScrollTo().performTextInput(text)
    }

    @Test
    fun `an export that ends behind another tab has its file to share`() {
        val world = SettingsWorld(SettingsWorld.account + ("GET /api/export" to "{}"), silent = setOf("GET /api/export"))
        page(SettingsRoute.export, world) {
            until { shows("export.create.button") }
            onNodeWithTag("export.create.button").performScrollTo().performClick()
            until { world.asked.any { it.path == "/api/export" } }
            leaveAndReturn { world.silent.clear() }
            until { shows("settings.export.full.share") }
            leaveAndReturn()
            until { shows("settings.export.full.share") }
            assertEquals("the export ran once", 1, world.asked.count { it.path == "/api/export" })
        }
    }

    @Test
    fun `a passphrase is still there after another tab`() = page(SettingsRoute.export, SettingsWorld()) {
        type("export.encrypted.passphrase", "a long passphrase")
        val before = typed("export.encrypted.passphrase")
        leaveAndReturn()
        assertEquals(before, typed("export.encrypted.passphrase"))
        assertEquals("a long passphrase".length, before.length)
    }

    @Test
    fun `the keys of WHOOP are still there after another tab`() =
        credentials(IntegrationRoute.whoop, listOf("settings.whoop.clientIdField", "settings.whoop.clientSecretField"))

    @Test
    fun `credentials of an app of one's own are still there after another tab`() =
        credentials(IntegrationRoute.polar, listOf("integration.byo.clientId", "integration.byo.clientSecret"))

    @Test
    fun `the address of a Nightscout is still there after another tab`() =
        credentials(IntegrationRoute.nightscout, listOf("settings.nightscout.urlField", "settings.nightscout.tokenField"))

    private fun credentials(service: IntegrationRoute, tags: List<String>) = page(SettingsIntegrationRoute(service), SettingsWorld()) {
        for (tag in tags) type(tag, "example")
        leaveAndReturn()
        for (tag in tags) assertEquals(tag, "example".length, typed(tag).length)
    }
}
