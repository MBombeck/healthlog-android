package dev.healthlog.android.screens.notifications

import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.screens.settings.SettingsWorld
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.Task
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The card that asks in the evening how somebody feels. */
class MoodReminderCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private fun profile(isOn: Boolean) = """{"username":"robin","locale":"en","timezone":"Europe/Berlin","moodReminderEnabled":$isOn}"""

    private fun world(answers: Map<String, String> = emptyMap()) = SettingsWorld(
        SettingsWorld.account + mapOf(
            "GET /api/user/profile" to profile(isOn = true),
            "GET /api/notifications/preferences" to """{"channels":[],"preferences":[],"eventTypes":[]}""",
            "GET /api/notifications/status" to """{"channels":[]}""",
            "GET /api/auth/me/notification-prefs" to """{"mood":{"reminderHour":21},"medication":{"lowStockRunwayDays":7},"updatedAt":null}""",
        ) + answers,
    )

    private val hour = "NotificationsScreen.moodReminderTime"
    private val switch = "NotificationsScreen.moodReminderToggle"

    private fun ComposeContentTestRule.open(world: SettingsWorld) {
        runOnIdle { Task { world.container.settingsStore.load() } }
        waitUntil(20_000) { onAllNodesWithTag(hour, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && world.asked.any { it.path == "/api/auth/me/notification-prefs" } }
        // The cards above grow with their answers and would push the switch from under the finger.
        waitUntil(20_000) { onAllNodesWithText("refused", useUnmergedTree = true).fetchSemanticsNodes().size >= 3 }
        onNodeWithTag(hour, useUnmergedTree = true).performScrollTo()
        waitForIdle()
    }

    /** The hour is one of the phone, so nothing is said about the zone of the profile. */
    @Test
    fun card() {
        val world = world()
        val screen = capture("notifications-mood-reminder", zone = ZoneId.of("America/New_York"), before = { open(world) }) { world.Stack(SettingsRoute.notifications) }
        assertTrue(screen.elements.any { it.id == switch } && screen.elements.any { it.id == hour })
        assertTrue(screen.elements.none { it.id == "datePicker.zone" })
        if (variant == CaptureVariant.germanLight) assertTrue("${screen.texts.map { it.text }}", screen.texts.any { it.text == "21:00" })
    }

    @Test
    fun `off goes to the server, and the hour with it`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val world = world(mapOf("PATCH /api/user/profile" to profile(isOn = false)))
        drive({ world.Stack(SettingsRoute.notifications) }) {
            open(world)
            onNodeWithTag(switch).performScrollTo().performClick()
            waitUntil(20_000) { onAllNodesWithTag(hour, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() && world.asked.any { it.method == "PATCH" } }
        }
        assertEquals("""{"moodReminderEnabled":false}""", world.asked.last { it.method == "PATCH" }.body)
    }

    @Test
    fun `a refused switch goes back`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val world = world()
        drive({ world.Stack(SettingsRoute.notifications) }) {
            open(world)
            onNodeWithTag(switch).performScrollTo().performClick()
            waitUntil(20_000) {
                waitForIdle()
                world.asked.any { it.method == "PATCH" } && world.container.settingsStore.error != null
            }
            onNodeWithTag(switch).assertIsOn()
        }
    }
}
