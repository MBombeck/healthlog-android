package dev.healthlog.android.screens.notifications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.TelegramConfig
import dev.healthlog.android.screens.settings.PlateField
import dev.healthlog.android.screens.settings.PlateKind
import dev.healthlog.android.stores.NotificationServicesStore
import dev.healthlog.android.util.localized

/** The `@State` of `TelegramChannelCard`. */
class TelegramChannelForm {
    var enabled by mutableStateOf(false)
    var chatId by mutableStateOf("")

    /** Only what is typed now. The stored token never comes back. */
    var botToken by mutableStateOf("")
    private var hydrated = false

    fun hydrate(config: TelegramConfig?) {
        if (hydrated || config == null) return
        enabled = config.enabled
        chatId = config.chatId.orEmpty()
        hydrated = true
    }

    fun invalid(config: TelegramConfig?): String? {
        val hasToken = botToken.isNotBlank() || config?.hasBotToken == true
        return if (enabled && (!hasToken || chatId.isBlank())) localized("notifications.telegram.validation.required") else null
    }

    suspend fun save(store: NotificationServicesStore) {
        store.saveTelegram(enabled, botToken.trim().ifEmpty { null }, chatId.trim().ifEmpty { null })
        if (store.telegram.error == null) botToken = ""
    }
}

@Composable
fun TelegramChannelCard(store: NotificationServicesStore) {
    val channel = store.telegram
    val form = rememberPageStore("notifications.telegram") { TelegramChannelForm() }
    LaunchedEffect(channel.config) { form.hydrate(channel.config) }
    ServiceChannelCard(
        "telegram", localizedString("notifications.telegram.title"), localizedString("notifications.telegram.enable"), form.enabled, { form.enabled = it },
        channel.isWorking, form.invalid(channel.config),
        onSave = { form.save(store) },
        onTest = {
            store.testTelegram()
            channel.testSucceeded
        },
        channel.testSucceeded, store.telegramErrorText,
        description = if (form.enabled && store.showsTelegramSendOnly) localizedString("notifications.telegram.sendOnly") else null,
    ) {
        PlateField(
            localizedString("notifications.telegram.token"), form.botToken, { form.botToken = it }, PlateKind.secret, Modifier.testTag("notifications.telegram.tokenField"),
            prompt = localizedString(if (channel.config?.hasBotToken == true) "notifications.channel.token.stored" else "notifications.telegram.tokenPlaceholder"),
        )
        PlateField(
            localizedString("notifications.telegram.chatId"), form.chatId, { form.chatId = it }, PlateKind.plain,
            Modifier.testTag("notifications.telegram.chatIdField"), prompt = localizedString("notifications.telegram.chatIdPlaceholder"),
        )
    }
}

// inlined: saveButton, testOkRow, testTick, test: ServiceChannelCard
// inlined: tokenPlaceholder, validationMessage, hydratedFromConfig, botTokenDraft: TelegramChannelForm and the prompt of the field
// inlined: hlSecretEntry, SecureField, TextField: PlateField
// omitted: DemoNotice, intercept: the public demo refuses the write itself
// inlined: notifications.telegram.card, notifications.telegram.testButton, notifications.telegram.testOk, notifications.telegram.error, notifications.telegram.saveButton: ServiceChannelCard names them after the channel
// inlined: hlIcon, HLIconSize.sm 0 of 1, role rowStatus 2 of 3: the lines of ServiceChannelCard, one for every channel
// inlined: HLSpace.xs 0 of 3, font hlCaption 0 of 2: PlateField draws the field with its name above it
