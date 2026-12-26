package dev.healthlog.android.screens.notifications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLTextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.EmailChannelConfig
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.models.NotificationChannelTestFailure.Reason
import dev.healthlog.android.stores.EmailChannelStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The `@State` of `EmailChannelCard`. */
class EmailChannelForm {
    var enabled by mutableStateOf(false)
    var recipient by mutableStateOf("")
    private var hydrated = false

    fun hydrate(config: EmailChannelConfig?) {
        if (hydrated || config == null) return
        enabled = config.enabled
        recipient = config.recipient
        hydrated = true
    }
}

object EmailChannelCard {
    fun validationMessage(enabled: Boolean, recipient: String): String? =
        if (enabled && recipient.isBlank()) localized("notifications.email.validation.required") else null

    /** The server tests what is stored, so an address that is only typed cannot be tested. */
    fun canTest(saved: EmailChannelConfig?, enabled: Boolean, recipient: String): Boolean =
        enabled && saved != null && saved.enabled && saved.recipient.isNotEmpty() && saved.recipient == recipient.trimmingWhitespacesAndNewlines()

    fun failureSentence(failure: NotificationChannelTestFailure): String {
        val reason = when (failure.reason) {
            Reason.credentialsRejected -> localized("notifications.email.testFailure.credentialsRejected")
            Reason.upstreamRejected -> localized("notifications.email.testFailure.upstreamRejected")
            Reason.upstreamError -> localized("notifications.email.testFailure.upstreamError")
            Reason.timeout -> localized("notifications.email.testFailure.timeout")
            Reason.connectionFailed -> localized("notifications.email.testFailure.connectionFailed")
            else -> localized("notifications.channel.testFailure.unknown")
        }
        return failure.smtpCode?.let { reason + " " + localized("notifications.channel.testFailure.smtpCode %lld", it) } ?: reason
    }
}

@Composable
fun EmailChannelCard(store: EmailChannelStore) {
    val form = rememberPageStore("notifications.email") { EmailChannelForm() }
    LaunchedEffect(store.config) { form.hydrate(store.config) }
    ServiceChannelCard(
        "email", localizedString("notifications.email.title"), localizedString("notifications.email.enable"), form.enabled, { form.enabled = it },
        store.isWorking, EmailChannelCard.validationMessage(form.enabled, form.recipient),
        onSave = { store.save(form.recipient.trimmingWhitespacesAndNewlines(), form.enabled) },
        onTest = {
            store.sendTest()
            store.testSucceeded
        },
        store.testSucceeded, store.error?.userFacingDescription,
        testFailure = store.testFailure?.let { { HLFormErrorText(EmailChannelCard.failureSentence(it), Modifier.testTag("notifications.email.testFailure")) } },
        canTest = EmailChannelCard.canTest(store.config, form.enabled, form.recipient),
        sentText = localizedString("notifications.email.test.sent"),
    ) {
        HLTextField(
            localizedString("notifications.email.recipient"), form.recipient, { form.recipient = it }, HLTextField.Kind.email,
            Modifier.testTag("notifications.email.recipientField"),
        )
    }
}

// inlined: saveButton, testTick, test, hydrated: ServiceChannelCard and EmailChannelForm
// inlined: trimmed: trimmingWhitespacesAndNewlines
// inlined: notifications.email.card, notifications.email.testButton, notifications.email.testOk, notifications.email.error, notifications.email.saveButton: ServiceChannelCard names them after the channel
