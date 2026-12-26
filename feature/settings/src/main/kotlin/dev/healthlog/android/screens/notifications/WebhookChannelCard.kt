package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.WebhookConfig
import dev.healthlog.android.models.WebhookFormat
import dev.healthlog.android.screens.settings.PlateField
import dev.healthlog.android.screens.settings.PlateKind
import dev.healthlog.android.stores.NotificationServicesStore
import dev.healthlog.android.util.localized

/** The `@State` of `WebhookChannelCard`. */
class WebhookChannelForm {
    var enabled by mutableStateOf(false)
    var url by mutableStateOf("")
    var headerName by mutableStateOf("")

    /** Only what is typed now. The stored value never comes back. */
    var headerValue by mutableStateOf("")
    var format by mutableStateOf(WebhookFormat.generic)
    private var hydrated = false

    fun hydrate(config: WebhookConfig?) {
        if (hydrated || config == null) return
        enabled = config.enabled
        url = config.url
        headerName = config.headerName
        format = config.format
        hydrated = true
    }

    val invalid: String?
        get() = if (enabled && url.isBlank()) localized("notifications.webhook.validation.required") else null

    suspend fun save(store: NotificationServicesStore) {
        store.saveWebhook(enabled, url.trim(), headerName.trim().ifEmpty { null }, headerValue.trim().ifEmpty { null }, format)
        if (store.webhook.error == null) headerValue = ""
    }
}

@Composable
fun WebhookChannelCard(store: NotificationServicesStore) {
    val channel = store.webhook
    val form = rememberPageStore("notifications.webhook") { WebhookChannelForm() }
    LaunchedEffect(channel.config) { form.hydrate(channel.config) }
    ServiceChannelCard(
        "webhook", localizedString("notifications.webhook.title"), localizedString("notifications.webhook.enable"), form.enabled, { form.enabled = it },
        channel.isWorking, form.invalid,
        onSave = { form.save(store) },
        onTest = {
            store.testWebhook()
            channel.testSucceeded
        },
        channel.testSucceeded, channel.error?.userFacingDescription,
        description = localizedString("notifications.webhook.services"),
        testFailure = channel.testFailure?.let { { ChannelTestFailureRow(it, "notifications.webhook.testFailure") } },
    ) {
        PlateField(
            localizedString("notifications.webhook.url"), form.url, { form.url = it }, PlateKind.url,
            Modifier.testTag("notifications.webhook.urlField"), prompt = localizedString("notifications.webhook.urlPlaceholder"),
        )
        PlateField(
            localizedString("notifications.webhook.headerName"), form.headerName, { form.headerName = it }, PlateKind.plain,
            Modifier.testTag("notifications.webhook.headerNameField"), prompt = localizedString("notifications.webhook.headerNamePlaceholder"),
        )
        PlateField(
            localizedString("notifications.webhook.headerValue"), form.headerValue, { form.headerValue = it }, PlateKind.secret,
            Modifier.testTag("notifications.webhook.headerValueField"),
            prompt = localizedString(if (channel.config?.hasHeaderValue == true) "notifications.channel.token.stored" else "notifications.webhook.headerValuePlaceholder"),
        )
        HLAdaptiveSegmentedPicker(
            localizedString("notifications.webhook.format.label"), WebhookFormat.selectable, form.format, { form.format = it },
            label = { localizedString(if (it == WebhookFormat.gotify) "notifications.webhook.format.gotify" else "notifications.webhook.format.generic") },
            Modifier.testTag("notifications.webhook.formatPicker"),
        )
    }
}

// inlined: saveButton, testOkRow, testTick, test: ServiceChannelCard
// inlined: headerValuePlaceholder, validationMessage, hydratedFromConfig, headerValueDraft, formatPicker: WebhookChannelForm and the fields
// inlined: hlSecretEntry, SecureField, TextField: PlateField
// inlined: notifications.webhook.card, notifications.webhook.testButton, notifications.webhook.testOk, notifications.webhook.error, notifications.webhook.saveButton: ServiceChannelCard names them after the channel
// inlined: hlIcon, HLIconSize.sm 0 of 1, role rowStatus 2 of 3: the lines of ServiceChannelCard, one for every channel
// inlined: HLSpace.xs 0 of 5, font hlCaption 0 of 3: PlateField draws the field with its name above it
