package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.NtfyConfig
import dev.healthlog.android.models.TelegramConfig
import dev.healthlog.android.models.TelegramWebhookState
import dev.healthlog.android.repositories.NotificationServicesRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ntfy, Telegram and the webhook: what is read, what is sent and what a failure leaves behind. */
class NotificationServicesStoreTests : StoreTest() {
    private var globals = """{"telegramGlobal":true,"ntfyGlobal":true,"webPushGlobal":true,"apiGlobal":true}"""
    private var telegram = """{"enabled":true,"hasBotToken":true,"chatId":"1"}"""
    private var write: () -> Answer = { Answer.data("""{"saved":true}""") }

    private fun store(): NotificationServicesStore {
        server.answer = { request ->
            when {
                request.method == "PUT" || request.method == "POST" -> write()
                request.url.encodedPath.endsWith("/ntfy") -> Answer.data("""{"enabled":true,"serverUrl":"https://ntfy.example.com","topic":"hl","hasAuthToken":true}""")
                request.url.encodedPath.endsWith("/telegram") -> Answer.data(telegram)
                request.url.encodedPath.endsWith("/webhook") -> Answer.data("""{"enabled":false,"url":"","headerName":"","hasHeaderValue":false}""")
                else -> Answer.data(globals)
            }
        }
        return NotificationServicesStore(NotificationServicesRepository(world.api))
    }

    private fun sent(path: String): JsonObject = server.requests.last { it.method == "PUT" && it.url.encodedPath == path }.json()
    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(checkNotNull(body).utf8()).jsonObject

    @Test
    fun `every card has what its channel holds`() = onMain {
        val store = store().also { it.load() }
        assertEquals(NtfyConfig(enabled = true, serverUrl = "https://ntfy.example.com", topic = "hl", hasAuthToken = true), store.ntfy.config)
        assertEquals(TelegramConfig(enabled = true, hasBotToken = true, chatId = "1"), store.telegram.config)
        assertTrue(store.showNtfyCard && store.showTelegramCard && store.webhook.config != null)
    }

    @Test
    fun `a logout leaves nothing of any channel`() = onMain {
        globals = """{"telegramGlobal":true,"ntfyGlobal":false,"webPushGlobal":true,"apiGlobal":true}"""
        val store = store().also { it.load() }
        assertNotNull(store.telegram.config)
        store.clearOnLogout()
        assertTrue(listOf(store.ntfy, store.telegram, store.webhook).all { it.config == null && it.error == null })
        assertTrue(store.showNtfyCard)
    }

    @Test
    fun `a channel the operator closed has no card and is not read`() = onMain {
        globals = """{"telegramGlobal":true,"ntfyGlobal":false,"webPushGlobal":true}"""
        val store = store().also { it.load() }
        assertFalse(store.showNtfyCard)
        assertNull(store.ntfy.config)
        assertTrue(store.showTelegramCard && server.requests.none { it.url.encodedPath.endsWith("/ntfy") })
    }

    @Test
    fun `not knowing what is allowed hides nothing`() = onMain {
        globals = "[]"
        val store = store().also { it.load() }
        assertTrue(store.showNtfyCard && store.showTelegramCard)
    }

    @Test
    fun `a secret is sent when it was typed, and never as an empty field`() = onMain {
        val store = store()
        store.saveNtfy(enabled = true, serverUrl = "https://ntfy.example.com", topic = "hl", authToken = "typed")
        assertEquals(setOf("enabled", "serverUrl", "topic", "authToken"), sent("/api/settings/ntfy").keys)
        store.saveNtfy(enabled = true, serverUrl = "https://ntfy.example.com", topic = "hl", authToken = null)
        assertEquals(setOf("enabled", "serverUrl", "topic"), sent("/api/settings/ntfy").keys)
        store.saveTelegram(enabled = true, botToken = "typed", chatId = "1")
        assertEquals(setOf("enabled", "botToken", "chatId"), sent("/api/settings/telegram").keys)
        assertNotNull("read again after the save", store.telegram.config)
    }

    @Test
    fun `a save that fails says so on its own card and keeps what was there`() = onMain {
        val store = store().also { it.load() }
        val before = store.ntfy.config
        write = { Answer.refusal(422, "validation.failed") }
        store.saveNtfy(enabled = true, serverUrl = "https://new.example.com", topic = "new", authToken = null)
        assertTrue(store.ntfy.error is HLError.Server && store.telegram.error == null)
        assertEquals(before, store.ntfy.config)
        assertFalse(store.ntfy.isWorking)
    }

    @Test
    fun `a test says that it arrived, or why not`() = onMain {
        val store = store()
        write = { Answer.data("""{"sent":true}""") }
        store.testNtfy()
        assertTrue(store.ntfy.testSucceeded && store.ntfy.error == null)
        write = { Answer.refusal(422, "telegram.credentials.missing") }
        store.testTelegram()
        assertFalse(store.telegram.testSucceeded)
        assertTrue(store.telegram.error is HLError.Server)
    }

    @Test
    fun `the state of the webhook is read, an unknown word costs nothing`() = onMain {
        val states = mapOf("\"active\"" to TelegramWebhookState.active, "\"unreachable\"" to TelegramWebhookState.unreachable, "null" to null, "\"pending\"" to null)
        for ((wire, state) in states) {
            telegram = """{"enabled":true,"hasBotToken":true,"chatId":"1","webhook":$wire}"""
            val store = store()
            assertFalse("nothing before it is read", store.showsTelegramSendOnly)
            store.load()
            assertEquals(wire, state, store.telegram.config?.webhookState)
            assertEquals(wire, state == TelegramWebhookState.unreachable, store.showsTelegramSendOnly)
        }
        assertFalse("webhook" in hlJson.encodeToString(TelegramConfig(enabled = false, hasBotToken = false)))
    }

    @Test
    fun `a token Telegram does not take has its own sentence, other refusals keep theirs`() = onMain {
        val store = store()
        write = { Answer.refusal(422, TelegramErrorWording.invalidTokenCode) }
        store.saveTelegram(enabled = true, botToken = null, chatId = "1")
        assertEquals(localized("notifications.telegram.error.invalidToken"), store.telegramErrorText)
        val missing = HLError.Server(422, "telegram.credentials.missing", "Bot token and chat ID are required.")
        assertEquals(missing.userFacingDescription, TelegramErrorWording.sentence(missing))
        assertEquals(HLError.Offline.userFacingDescription, TelegramErrorWording.sentence(HLError.Offline))
    }
}
