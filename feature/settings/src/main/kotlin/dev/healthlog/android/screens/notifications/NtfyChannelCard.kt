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
import dev.healthlog.android.models.NtfyConfig
import dev.healthlog.android.screens.settings.PlateField
import dev.healthlog.android.screens.settings.PlateKind
import dev.healthlog.android.stores.NotificationServicesStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.url

/** The `@State` of `NtfyChannelCard`. */
class NtfyChannelForm {
    var enabled by mutableStateOf(false)
    var serverUrl by mutableStateOf(defaultServer)
    var topic by mutableStateOf("")

    /** Only what is typed now. The stored token never comes back. */
    var authToken by mutableStateOf("")
    private var hydrated = false

    fun hydrate(config: NtfyConfig?) {
        if (hydrated || config == null) return
        enabled = config.enabled
        serverUrl = config.serverUrl.ifEmpty { defaultServer }
        topic = config.topic
        hydrated = true
    }

    val invalid: String?
        get() = if (enabled && (serverUrl.isBlank() || topic.isBlank())) localized("notifications.ntfy.validation.required") else null

    suspend fun save(store: NotificationServicesStore) {
        store.saveNtfy(enabled, serverUrl.trim(), topic.trim(), authToken.trim().ifEmpty { null })
        if (store.ntfy.error == null) authToken = ""
    }

    companion object {
        const val defaultServer = "https://ntfy.sh"
    }
}

@Composable
fun NtfyChannelCard(store: NotificationServicesStore) {
    val channel = store.ntfy
    val form = rememberPageStore("notifications.ntfy") { NtfyChannelForm() }
    LaunchedEffect(channel.config) { form.hydrate(channel.config) }
    ServiceChannelCard(
        "ntfy", localizedString("notifications.ntfy.title"), localizedString("notifications.ntfy.enable"), form.enabled, { form.enabled = it },
        channel.isWorking, form.invalid,
        onSave = { form.save(store) },
        onTest = {
            store.testNtfy()
            channel.testSucceeded
        },
        channel.testSucceeded, channel.error?.userFacingDescription,
        testFailure = channel.testFailure?.let { { ChannelTestFailureRow(it, "notifications.ntfy.testFailure") } },
    ) {
        PlateField(
            localizedString("notifications.ntfy.server"), form.serverUrl, { form.serverUrl = it }, PlateKind.url,
            Modifier.testTag("notifications.ntfy.serverField"), prompt = NtfyChannelForm.defaultServer,
        )
        PlateField(
            localizedString("notifications.ntfy.topic"), form.topic, { form.topic = it }, PlateKind.plain,
            Modifier.testTag("notifications.ntfy.topicField"), prompt = localizedString("notifications.ntfy.topicPlaceholder"),
        )
        PlateField(
            localizedString("notifications.ntfy.token"), form.authToken, { form.authToken = it }, PlateKind.secret, Modifier.testTag("notifications.ntfy.tokenField"),
            prompt = localizedString(if (channel.config?.hasAuthToken == true) "notifications.channel.token.stored" else "notifications.ntfy.tokenPlaceholder"),
        )
    }
}

// inlined: saveButton, testOkRow, testTick, test: ServiceChannelCard
// inlined: tokenPlaceholder, validationMessage, hydratedFromConfig, authTokenDraft: NtfyChannelForm and the prompt of the field
// inlined: hlSecretEntry, SecureField, TextField: PlateField
// inlined: notifications.ntfy.card, notifications.ntfy.testButton, notifications.ntfy.testOk, notifications.ntfy.error, notifications.ntfy.saveButton: ServiceChannelCard names them after the channel
// inlined: hlIcon, HLIconSize.sm 0 of 1, role rowStatus 2 of 3: the lines of ServiceChannelCard, one for every channel
// inlined: HLSpace.xs 0 of 4, font hlCaption 0 of 3: PlateField draws the field with its name above it
