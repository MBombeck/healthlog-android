package dev.healthlog.android.screens.settings

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The way to the profiles in one's care stands on the account page of a guardian and of nobody else. */
class ManagedProfilesRowTests(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val row = "settings.account.managedProfilesRow"

    private fun access(vararg kinds: String): String {
        val accounts = kinds.withIndex().joinToString(",") { (index, kind) ->
            """{"accountId":"other-$index","username":"other$index","level":"manage","recordKind":"$kind","access":"write","canWrite":true,"sections":null}"""
        }
        return """{"accounts":[$accounts],"active":null,"canSwitch":${kinds.isNotEmpty()},"recordKind":"self"}"""
    }

    private fun account(vararg kinds: String, steps: ComposeContentTestRule.(SettingsWorld) -> Unit) {
        assumeTrue("the language and the size of the text change nothing here", variant == CaptureVariant.englishDark)
        val me = SettingsWorld.account.getValue("GET /api/auth/me").dropLast(1)
        val world = SettingsWorld(SettingsWorld.account + ("GET /api/auth/me" to """$me,"id":"user-1","username":"robin","accountAccess":${access(*kinds)}}"""))
        drive({ world.Stack(SettingsRoute.account) }) {
            // The answer has to be there, or a missing row would prove nothing.
            waitUntil(10_000) {
                waitForIdle()
                world.asked.any { it.path == "/api/auth/me" }
            }
            settle()
            steps(world)
        }
    }

    private fun ComposeContentTestRule.rows() = onAllNodes(hasTestTag(row)).fetchSemanticsNodes().size

    @Test
    fun `a guardian finds the way to the profiles in the browser`() = account("shared", "managed") { world ->
        assertEquals(1, rows())
        onNodeWithTag(row).performScrollTo().performClick()
        waitForIdle()
        assertEquals(listOf("https://health.example.org/settings/access"), world.opened)
    }

    @Test
    fun `no profiles, no row`() = account { assertEquals(0, rows()) }

    @Test
    fun `a record shared by an adult brings no row`() = account("shared") { assertEquals(0, rows()) }
}
