package dev.healthlog.android.screens.notifications

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.screens.settings.SettingsWorld
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import org.junit.Assert.assertTrue
import org.junit.Test

/** The forms of the channels a person sets up: ntfy, Telegram, webhook and e-mail. */
class ChannelCardsCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private fun card(channel: String, answers: Map<String, String> = stored, name: String = "channel-$channel", before: ComposeContentTestRule.() -> Unit = {}) {
        val world = SettingsWorld(SettingsWorld.account + page + answers)
        val screen = capture(name, before = {
            waitUntil(30_000) { onAllNodesWithTag("notifications.$channel.saveButton").fetchSemanticsNodes().isNotEmpty() }
            // The other cards take their height when their own answers are there.
            settle()
            onNodeWithTag("notifications.$channel.card", useUnmergedTree = true).performScrollTo()
            before()
        }) { world.Stack(SettingsRoute.notifications) }
        assertTrue(screen.elements.any { it.id?.startsWith("notifications.$channel.") == true })
    }

    @Test fun ntfy() = card("ntfy")

    @Test fun telegram() = card("telegram")

    @Test fun webhook() = card("webhook")

    @Test fun email() = card("email")

    @Test fun unanswered() = card("ntfy", answers = emptyMap(), name = "channel-unanswered")

    @Test fun refusedTest() = card("ntfy", name = "channel-test-failed") {
        waitUntil(30_000) { onAllNodesWithTag("notifications.ntfy.testButton").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("notifications.ntfy.testButton").performScrollTo().performClick()
        waitForIdle()
    }

    private companion object {
        val page = mapOf(
            "GET /api/notifications/preferences" to """{"channels":[{"id":"c1","type":"NTFY","label":"ntfy","enabled":true,"globallyEnabled":true}],"preferences":[],"eventTypes":["MEDICATION_REMINDER"]}""",
            "GET /api/notifications/status" to """{"channels":[]}""",
            "GET /api/auth/me/notification-prefs" to """{"medication":{"lowStockRunwayDays":7},"updatedAt":null}""",
        )
        val stored = mapOf(
            "GET /api/settings/ntfy" to """{"enabled":true,"serverUrl":"https://ntfy.example.org","topic":"healthlog","hasAuthToken":true}""",
            "GET /api/settings/telegram" to """{"enabled":true,"hasBotToken":true,"chatId":"1001","webhook":"unreachable"}""",
            "GET /api/settings/webhook" to """{"enabled":false,"url":"https://hooks.example.org/a","headerName":"X-Key","hasHeaderValue":true,"format":"gotify"}""",
            "GET /api/settings/email" to """{"enabled":true,"recipient":"robin@example.org","smtpConfigured":true}""",
            "GET /api/settings/global-services" to "{}",
        )
    }
}
