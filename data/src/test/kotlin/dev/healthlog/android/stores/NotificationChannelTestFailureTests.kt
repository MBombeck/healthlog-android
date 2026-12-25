package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.models.NotificationChannelTestFailure.Reason
import dev.healthlog.android.models.WebhookFormat
import dev.healthlog.android.repositories.NotificationServicesRepository
import dev.healthlog.android.util.HLError
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The layout of the webhook, and why a test did not arrive. */
class NotificationChannelTestFailureTests : StoreTest() {
    private val repo by lazy { NotificationServicesRepository(world.api) }
    private fun refused(status: Int, meta: String) = Answer(status, """{"data":null,"error":"The webhook answered HTTP 401.","meta":$meta}""")
    private suspend fun tested(answer: Answer): NotificationServicesStore {
        server.answer = { answer }
        return NotificationServicesStore(repo).also { it.testWebhook() }
    }

    @Test
    fun `the layout is read, an old server has the general one, a new word is unknown`() = onMain {
        val formats = mapOf(""","format":"gotify"""" to WebhookFormat.gotify, "" to WebhookFormat.generic, ""","format":"matrix"""" to WebhookFormat.unknown)
        for ((wire, format) in formats) {
            server.answer = { Answer.data("""{"enabled":true,"url":"https://push.example.org/message","headerName":"X-Key","hasHeaderValue":true$wire}""") }
            val config = repo.webhookConfig()
            assertEquals(format, config.format)
            assertTrue(config.hasHeaderValue)
        }
    }

    @Test
    fun `a chosen layout is sent, an unknown one and an unchanged secret are not`() = onMain {
        server.answer = { Answer.data("""{"saved":true}""") }
        for ((format, wire) in mapOf(WebhookFormat.gotify to "\"gotify\"", WebhookFormat.generic to "\"generic\"", null to null, WebhookFormat.unknown to null)) {
            repo.saveWebhook(enabled = true, url = "https://push.example.org/message", headerName = "X-Key", headerValue = null, format = format)
            val sent = Json.parseToJsonElement(checkNotNull(server.requests.last().body).utf8()).jsonObject
            assertEquals(wire, sent["format"]?.toString())
            assertFalse("headerValue" in sent)
        }
    }

    @Test
    fun `a refused test names the cause and is sent once`() = onMain {
        val store = tested(refused(502, """{"errorCode":"credentials_rejected","upstreamStatus":401,"upstreamBody":"invalid token"}"""))
        assertEquals("another attempt is another message", 1, server.requests.size)
        assertNull(store.webhook.error)
        assertFalse(store.webhook.testSucceeded)
        assertEquals(NotificationChannelTestFailure(Reason.credentialsRejected, upstreamStatus = 401, upstreamBody = "invalid token"), store.webhook.testFailure)
    }

    @Test
    fun `a timeout, a closed private address and a cause nobody knows are named too`() = onMain {
        val causes = mapOf((502 to "timeout") to Reason.timeout, (422 to "private_origin_not_approved") to Reason.privateOriginNotApproved, (502 to "relay_on_fire") to Reason.unknown)
        for ((refusal, reason) in causes) {
            val store = tested(refused(refusal.first, """{"errorCode":"${refusal.second}"}"""))
            assertEquals(NotificationChannelTestFailure(reason) to null, store.webhook.testFailure to store.webhook.error)
        }
    }

    @Test
    fun `a failure the server cannot name stays an error`() = onMain {
        val store = tested(Answer(500, """{"data":null,"error":"Failed to send test message"}"""))
        assertNull(store.webhook.testFailure)
        assertEquals(500, (store.webhook.error as HLError.Server).status)
    }
}
