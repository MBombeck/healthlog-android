package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.EmailChannelConfig
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.models.NotificationChannelTestFailure.Reason
import dev.healthlog.android.models.NtfyConfig
import dev.healthlog.android.models.TelegramConfig
import dev.healthlog.android.models.WebhookConfig
import dev.healthlog.android.testing.AppWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The forms of the channels, with the cases of the cards from `EmailChannelTests` and `NotificationChannelTestFailureTests` of iOS. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChannelCardTests {
    @get:Rule
    val words = AppWords()

    @Test
    fun `a form takes the stored values once and keeps what is typed`() {
        val form = NtfyChannelForm()
        form.hydrate(null)
        form.hydrate(NtfyConfig(enabled = true, serverUrl = "", topic = "hl"))
        assertEquals(Triple(true, NtfyChannelForm.defaultServer, "hl"), Triple(form.enabled, form.serverUrl, form.topic))
        form.topic = "typed"
        form.hydrate(NtfyConfig(enabled = false, serverUrl = "https://other.example", topic = "stored"))
        assertEquals("typed", form.topic)
    }

    @Test
    fun `switched on a channel needs its fields, switched off nothing`() {
        val ntfy = NtfyChannelForm()
        assertNull(ntfy.invalid)
        ntfy.enabled = true
        assertNotNull(ntfy.invalid)
        ntfy.topic = "hl"
        assertNull(ntfy.invalid)
        val webhook = WebhookChannelForm().also { it.hydrate(WebhookConfig(enabled = true, url = "")) }
        assertNotNull(webhook.invalid)
        val telegram = TelegramChannelForm()
        telegram.enabled = true
        telegram.chatId = "1"
        assertNotNull("no token anywhere", telegram.invalid(null))
        assertNull("the stored one counts", telegram.invalid(TelegramConfig(enabled = false, hasBotToken = true)))
    }

    @Test
    fun `an e-mail is tested only to the address that is stored`() {
        val saved = EmailChannelConfig(enabled = true, recipient = "a@b.example", smtpConfigured = true)
        assertNotNull(EmailChannelCard.validationMessage(enabled = true, recipient = "  "))
        assertNull(EmailChannelCard.validationMessage(enabled = false, recipient = ""))
        assertTrue(EmailChannelCard.canTest(saved, enabled = true, recipient = " a@b.example "))
        assertFalse(EmailChannelCard.canTest(saved, enabled = true, recipient = "other@b.example"))
        assertFalse(EmailChannelCard.canTest(saved, enabled = false, recipient = "a@b.example") || EmailChannelCard.canTest(null, true, "a@b.example"))
        assertFalse(EmailChannelCard.canTest(saved.copy(enabled = false), enabled = true, recipient = "a@b.example"))
    }

    @Test
    fun `a failure adds the number of the service, and every cause has its own words`() {
        val http = ChannelTestFailureRow.sentence(NotificationChannelTestFailure(Reason.upstreamRejected, upstreamStatus = 400))
        assertTrue(http, http.startsWith(ChannelTestFailureRow.reasonText(Reason.upstreamRejected)) && "400" in http)
        assertTrue("550" in ChannelTestFailureRow.sentence(NotificationChannelTestFailure(Reason.upstreamRejected, smtpCode = 550)))
        assertEquals(Reason.entries.size, Reason.entries.map(ChannelTestFailureRow::reasonText).toSet().size)
        val mail = listOf(Reason.credentialsRejected, Reason.upstreamRejected, Reason.upstreamError, Reason.timeout, Reason.connectionFailed)
            .map { EmailChannelCard.failureSentence(NotificationChannelTestFailure(it)) }
        assertEquals(5, mail.toSet().size)
        assertTrue(mail.none { it.startsWith("notifications.") || "relay" in it.lowercase() })
        assertTrue("550" in EmailChannelCard.failureSentence(NotificationChannelTestFailure(Reason.upstreamRejected, smtpCode = 550)))
    }
}
