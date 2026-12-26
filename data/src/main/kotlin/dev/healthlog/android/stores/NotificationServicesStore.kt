package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.APIRefusalDetail
import dev.healthlog.android.models.GlobalServicesFlags
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.models.NotificationChannelTestResult
import dev.healthlog.android.models.NtfyConfig
import dev.healthlog.android.models.TelegramConfig
import dev.healthlog.android.models.WebhookConfig
import dev.healthlog.android.models.WebhookFormat
import dev.healthlog.android.repositories.NotificationServicesRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** ntfy, Telegram and the webhook, each with its own state: one that fails says nothing about the others. */
class NotificationServicesStore(private val repo: NotificationServicesRepository) : LogoutClearable {
    /** What one card shows beside its form. */
    class Channel<Config : Any> {
        var config: Config? by mutableStateOf(null)
            internal set
        var isWorking by mutableStateOf(false)
            internal set
        var error: HLError? by mutableStateOf(null)
            internal set
        var testSucceeded by mutableStateOf(false)
            internal set
        var testFailure: NotificationChannelTestFailure? by mutableStateOf(null)
            internal set

        internal fun clear() {
            config = null
            isWorking = false
            error = null
            testSucceeded = false
            testFailure = null
        }
    }

    val ntfy = Channel<NtfyConfig>()
    val telegram = Channel<TelegramConfig>()
    val webhook = Channel<WebhookConfig>()
    var globals: GlobalServicesFlags by mutableStateOf(GlobalServicesFlags.allEnabled)
        private set

    val showNtfyCard: Boolean
        get() = globals.ntfyGlobal
    val showTelegramCard: Boolean
        get() = globals.telegramGlobal

    val telegramErrorText: String?
        get() = telegram.error?.let(TelegramErrorWording::sentence)
    val showsTelegramSendOnly: Boolean
        get() = telegram.config?.isSendOnly == true

    suspend fun load() {
        loadGlobals()
        coroutineScope {
            launch { loadNtfy() }
            launch { loadTelegram() }
            launch { loadWebhook() }
        }
    }

    /** Unknown means allowed: a card that cannot be used says so, one that is missing says nothing. */
    suspend fun loadGlobals() {
        globals = try {
            repo.globalServices()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            GlobalServicesFlags.allEnabled
        }
    }

    suspend fun loadNtfy() {
        if (globals.ntfyGlobal) ntfy.reload { repo.ntfyConfig() }
    }

    suspend fun loadTelegram() {
        if (globals.telegramGlobal) telegram.reload { repo.telegramConfig() }
    }

    suspend fun loadWebhook() = webhook.reload { repo.webhookConfig() }

    suspend fun saveNtfy(enabled: Boolean, serverUrl: String, topic: String, authToken: String?) = ntfy.working {
        repo.saveNtfy(enabled, serverUrl, topic, authToken)
        loadNtfy()
    }

    suspend fun saveTelegram(enabled: Boolean, botToken: String?, chatId: String?) = telegram.working {
        repo.saveTelegram(enabled, botToken, chatId)
        loadTelegram()
    }

    suspend fun saveWebhook(enabled: Boolean, url: String, headerName: String?, headerValue: String?, format: WebhookFormat? = null) = webhook.working {
        repo.saveWebhook(enabled, url, headerName, headerValue, format)
        loadWebhook()
    }

    suspend fun testNtfy() = ntfy.test { repo.testNtfy() }

    suspend fun testTelegram() = telegram.test { repo.testTelegram() }

    suspend fun testWebhook() = webhook.test { repo.testWebhook() }

    /** Addresses and topics of the account. */
    override fun clearOnLogout() {
        globals = GlobalServicesFlags.allEnabled
        for (channel in listOf(ntfy, telegram, webhook)) channel.clear()
    }

    private suspend fun <Config : Any> Channel<Config>.reload(read: suspend () -> Config) {
        error = null
        reporting({ error = it }) { config = read() }
    }

    private suspend fun Channel<*>.test(send: suspend () -> NotificationChannelTestResult) = working {
        try {
            testSucceeded = send().sent
        } catch (refusal: APIRefusalDetail) {
            testFailure = NotificationChannelTestFailure(refusal)
        }
    }

    private suspend fun Channel<*>.working(body: suspend () -> Unit) {
        isWorking = true
        error = null
        testSucceeded = false
        testFailure = null
        try {
            reporting({ error = it }, body)
        } finally {
            isWorking = false
        }
    }
}

/** Telegram refuses a wrong token only when the server registers its address there. */
object TelegramErrorWording {
    const val invalidTokenCode = "telegram.webhook.invalidToken"

    fun sentence(`for`: HLError): String =
        if ((`for` as? HLError.Server)?.code == invalidTokenCode) localized("notifications.telegram.error.invalidToken") else `for`.userFacingDescription
}

// inlined: ntfyWorking, telegramWorking, webhookWorking, ntfyError, telegramError, webhookError, ntfyTestSucceeded, telegramTestSucceeded, webhookTestSucceeded, ntfyTestFailure, webhookTestFailure: Channel
// omitted: DemoNotice, intercept: the public demo refuses a test itself
