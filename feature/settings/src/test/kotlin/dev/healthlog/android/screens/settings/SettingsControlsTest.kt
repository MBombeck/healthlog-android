package dev.healthlog.android.screens.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/**
 * No control of the settings leads nowhere. Each one is tapped alone on a fresh
 * page: then the page looks different, another one lies over it, the server was
 * asked, or the browser or another app was opened.
 */
class SettingsControlsTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    @Test
    fun account() = everyControlActs(SettingsRoute.root, SettingsRoute.account, SettingsRoute.dashboard, SettingsRoute.modules, SettingsRoute.healthScore, SettingsRoute.advanced)

    @Test
    fun security() = everyControlActs(SettingsRoute.security, SettingsRoute.passkeys, SettingsRoute.twoFactor, SettingsRoute.sessions)

    @Test
    fun data() = everyControlActs(SettingsRoute.serverSync, SettingsRoute.export, SettingsRoute.importData, SettingsRoute.sources, SettingsRoute.sourcePriorityEditor)

    @Test
    fun assistants() = everyControlActs(SettingsRoute.assistant, SettingsRoute.mcp, SettingsRoute.apiTokens)

    @Test
    fun integrations() = everyControlActs(SettingsRoute.integrations, *IntegrationRoute.entries.map { SettingsIntegrationRoute(it) }.toTypedArray())

    /** Each library is the same row, the first few speak for all. */
    @Test
    fun about() = everyControlActs(SettingsRoute.about, SettingsRoute.licenses, atMost = 8)

    private val application get() = shadowOf(ApplicationProvider.getApplicationContext<Application>())

    private fun everyControlActs(vararg routes: Any, atMost: Int = 60) {
        assumeTrue("the language and the size of the text change nothing here", variant == CaptureVariant.englishDark)
        var round by mutableIntStateOf(0)
        var route = routes.first()
        lateinit var world: SettingsWorld
        val idle = mutableListOf<String>()
        drive({
            key(round) { remember { SettingsWorld().also { world = it } }.Stack(route) }
        }) {
            for (page in routes) {
                for (index in 0 until atMost) {
                    route = page
                    round += 1
                    settle()
                    application.clearNextStartedActivities()
                    val controls = onAllNodes(control)
                    if (index >= controls.fetchSemanticsNodes().size) break
                    val one = controls[index]
                    val name = one.fetchSemanticsNode().config.let { it.getOrNull(SemanticsProperties.TestTag) ?: it.getOrNull(SemanticsProperties.Text) }
                    // What stands in the bar has nothing to scroll.
                    runCatching { one.performScrollTo() }
                    settle()
                    // The shell answers the last one with the sheet that asks for the consent.
                    fun trace() = listOf(
                        look(), world.asked.size, world.opened.size, world.container.appRouter.morePath.size, application.peekNextStartedActivity() != null,
                        world.container.aiConsentStore.explicitPromptToken,
                    )
                    val before = trace()
                    one.performSemanticsAction(SemanticsActions.OnClick)
                    settle()
                    if (trace() == before) idle += "$page: $name"
                }
            }
        }
        assertEquals(emptyList<String>(), idle)
    }

    /** The answers come on another thread, so the page counts as quiet once it has looked the same three times. */
    private fun ComposeContentTestRule.settle() {
        var last = ""
        var same = 0
        repeat(100) {
            waitForIdle()
            val now = look()
            same = if (now == last) same + 1 else 0
            if (same == 2) return
            last = now
            Thread.sleep(20)
        }
    }

    private fun ComposeContentTestRule.look(): String = buildString {
        fun walk(node: SemanticsNode) {
            for (property in shown) append(node.config.getOrNull(property)).append('|')
            append(node.boundsInRoot).append('\n')
            for (child in node.children) walk(child)
        }
        for (root in onAllNodes(isRoot()).fetchSemanticsNodes()) walk(root)
    }

    private companion object {
        /** A field only takes the cursor, and the choice that is made already stays. The way back leads off the page the test stands on. */
        val control = hasClickAction() and isEnabled() and !hasSetTextAction() and !isSelected() and !hasTestTag("BackButton")
        val shown: List<SemanticsPropertyKey<*>> = listOf(
            SemanticsProperties.TestTag, SemanticsProperties.Text, SemanticsProperties.EditableText, SemanticsProperties.ContentDescription,
            SemanticsProperties.StateDescription, SemanticsProperties.ToggleableState, SemanticsProperties.Selected,
        )
    }
}
