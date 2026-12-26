package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLIdentifierText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ConnectionDetails
import dev.healthlog.android.models.ConnectionPlace
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.ConnectionStage
import dev.healthlog.android.stores.ConnectionStore
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale

/**
 * The key or the client secret of a form. It stays with its page while another
 * tab is in front, as the `@State` of iOS does, and only in memory: the state
 * the system saves is written to the storage of the phone.
 */
@Stable
internal class SecretDraft {
    var text by mutableStateOf("")
}

object ConnectionDetailsForm {
    /** "90 Tage", in the words the system has for it. */
    fun validityText(days: Int, locale: Locale = AppLanguage.current.formattingLocale): String =
        LocaleFormats.current.wideDuration(days, LocaleFormats.DurationUnit.days, locale)
}

/**
 * The address and the key of a source without a sign-in, in the order its row
 * of the table names them. For the first connection and for replacing the
 * details later. Both are cleared once the server took them and never shown
 * again.
 */
@Composable
internal fun ConnectionDetailsForm(
    store: ConnectionStore,
    /** The word on the button. */
    saves: String,
    /** Whether the server took it. */
    onEnd: (Boolean) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val provider = store.provider
    val key = rememberPageStore("connection.key") { SecretDraft() }
    val details = ConnectionDetails(store.draft, key = key.text)
    for (field in provider.fields) DetailsRow(store, field, key)
    provider.keyPageURL?.let { page ->
        HLTextLink(localizedString("connection.keyPage"), page, Modifier.testTag("connection.keyPage"), HLTextRole.rowSubtitle.font)
    }
    ConnectionGuideLink(provider)
    HLButton(
        saves, Modifier.testTag("connection.details.save"), width = HLButton.Width.fitted, isLoading = store.isWorking,
        enabled = details.isComplete(`for` = provider) && !store.isWorking,
    ) {
        Task {
            val connected = store.connect(details)
            if (connected) key.text = ""
            onEnd(connected)
        }
    }
}

@Composable
private fun DetailsRow(store: ConnectionStore, field: ConnectionProvider.Field, key: SecretDraft) {
    val draft = store.draft
    when (field) {
        ConnectionProvider.Field.Address -> {
            val label = localizedString("connection.field.address")
            HLFormField(label) {
                PlateField(
                    null, draft.address, { store.draft = store.draft.copy(address = it) }, PlateKind.url, Modifier.testTag("connection.field.address"),
                    spoken = label, prompt = "https://",
                )
            }
        }
        is ConnectionProvider.Field.Key -> {
            val label = localizedString(if (field.isOptional) "connection.field.keyOptional" else "connection.field.key")
            HLFormField(label) {
                PlateField(
                    null, key.text, { key.text = it }, PlateKind.secret, Modifier.testTag("connection.field.key"), spoken = label,
                    prompt = localizedString("connection.field.key.prompt"),
                )
            }
        }
        ConnectionProvider.Field.Validity -> HLFormPicker(
            localizedString("connection.field.validity"), draft.validityDays, { store.draft = store.draft.copy(validityDays = it) },
            listOf(null) + ConnectionDetails.validityChoices, Modifier.testTag("connection.field.validity"),
        ) { days -> if (days == null) localizedString("connection.field.validity.unknown") else ConnectionDetailsForm.validityText(days) }
        ConnectionProvider.Field.Region -> HLFormPicker(
            localizedString("connection.field.region"), draft.region, { store.draft = store.draft.copy(region = it) }, ConnectionDetails.Region.entries,
            Modifier.testTag("connection.field.region"),
        ) { region -> localizedString(if (region == ConnectionDetails.Region.china) "connection.field.region.china" else "connection.field.region.global") }
    }
}

/** An app of the person's own at the service: its Client ID and Client Secret, and the one address the service asks for when the app is registered. */
@Composable
internal fun ConnectionAppForm(store: ConnectionStore, baseURL: URL?, onEnd: (Boolean) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val secret = rememberPageStore("connection.secret") { SecretDraft() }
    val clientID = store.draft.clientID.trimmingWhitespacesAndNewlines()
    val clientSecret = secret.text.trimmingWhitespacesAndNewlines()
    Text(localizedString("connection.ownApp.intro %@", store.provider.displayName), HLTextRole.rowSubtitle)
    baseURL?.let { store.provider.returnAddress(on = it) }?.let { address ->
        HLFormField(localizedString("connection.ownApp.returnAddress")) {
            HLIdentifierText(address.absoluteString, Modifier.testTag("connection.ownApp.returnAddress"))
        }
    }
    val idLabel = localizedString("integration.byo.clientId.placeholder")
    HLFormField(idLabel) {
        PlateField(
            null, store.draft.clientID, { store.draft = store.draft.copy(clientID = it) }, PlateKind.plain, Modifier.testTag("integration.byo.clientId"), spoken = idLabel,
        )
    }
    val secretLabel = localizedString("integration.byo.clientSecret.placeholder")
    HLFormField(secretLabel) {
        PlateField(null, secret.text, { secret.text = it }, PlateKind.secret, Modifier.testTag("integration.byo.clientSecret"), spoken = secretLabel)
    }
    ConnectionGuideLink(store.provider)
    // The one main action while the page asks for the app; beside a sign-in or a connection it is the second.
    HLButton(
        localizedString("integration.byo.save"), Modifier.testTag("integration.byo.save"),
        variant = if (store.stage == ConnectionStage.needsOwnApp) HLButton.Variant.primary else HLButton.Variant.secondary,
        width = HLButton.Width.fitted, isLoading = store.isWorking, enabled = clientID.isNotEmpty() && clientSecret.isNotEmpty() && !store.isWorking,
    ) {
        Task {
            val saved = store.saveCredentials(clientID, clientSecret)
            if (saved) secret.text = ""
            onEnd(saved)
        }
    }
}

/** The setup guide of a source, in the browser. */
@Composable
internal fun ConnectionGuideLink(provider: ConnectionProvider) {
    val guide = provider.guideURL ?: return
    HLTextLink(localizedString("connection.guide"), guide, Modifier.testTag("connection.guide"), HLTextRole.rowSubtitle.font)
}

/** The home place Dawarich measures the time away from home against. */
@Composable
internal fun ConnectionHomeCard(store: ConnectionStore, places: List<ConnectionPlace>) =
    HLCard(localizedString("connection.home.title"), footer = localizedString("connection.home.footer")) {
        val chosen = store.chosenHomeID
        val ids = places.map { it.id }
        // Until a place is chosen here, the first entry says whether one is chosen at all; the server does not say which.
        HLFormPicker(
            localizedString("connection.home.place"), chosen, { id -> if (id != null && id != chosen) Task { store.saveHome(placeID = id) } },
            if (chosen == null) listOf(null) + ids else ids, Modifier.testTag("connection.home.place"), enabled = !store.isWorking,
        ) { id ->
            places.firstOrNull { it.id == id }?.name
                ?: localizedString(if (store.status?.homePlaceSet == true) "connection.home.set" else "connection.home.unset")
        }
    }

// inlined: row, save, label, options, selection, isComplete, trimmed: the parts above
// inlined: hlSecretEntry, SecureField, textInputAutocapitalization, autocorrectionDisabled, keyboardType, textContentType, hlFieldPlate: PlateField
// omitted: onDisappear: the page store goes with the page
