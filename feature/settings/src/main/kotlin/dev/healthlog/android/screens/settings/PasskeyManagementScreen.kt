package dev.healthlog.android.screens.settings

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.Alert
import dev.healthlog.android.designsystem.AlertButton
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.PasskeyEntry
import dev.healthlog.android.models.auth.WebAuthnKeyName
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.PasskeyManagementStore
import dev.healthlog.android.util.Task

/** The passkeys of the account. A new one is made in the browser, as on iOS. */
@Composable
fun PasskeyManagementScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.passkeyManagementStore
    var renameTarget by remember { mutableStateOf<PasskeyEntry?>(null) }
    LaunchedEffect(Unit) { store.load() }
    HLNavigationPage(onBack, title = localizedString("settings.passkeys.title")) {
        SettingsRefresh({ store.load() }) {
            HLForm {
                Section(header = { HLSectionHeader(localizedString("settings.passkeys.registered")) }) {
                    when {
                        store.isLoading && store.passkeys.isEmpty() -> CenteredProgress()
                        store.passkeys.isEmpty() -> HLEmptyNote(localizedString("settings.passkeys.empty.title"))
                        else -> for (passkey in store.passkeys) key(passkey.id) { PasskeyRow(store, passkey) { renameTarget = passkey } }
                    }
                }
                Section(header = { HLSectionHeader(localizedString("settings.passkeys.web.title")) }) {
                    WebSecurityRow(container, "settings.passkeys.webLink", localizedString("settings.passkeys.web.link"))
                    Text(localizedString("settings.passkeys.web.footer"), HLTextRole.note)
                }
            }
        }
    }
    renameTarget?.let { target -> RenameAlert(target, { renameTarget = null }) { name -> Task { store.rename(id = target.id, name = name) } } }
    HlAcknowledgeAlert(localizedString("settings.passkeys.error.title"), store.error, store::clearError) { it.userFacingDescription }
}

@Composable
private fun PasskeyRow(store: PasskeyManagementStore, passkey: PasskeyEntry, rename: () -> Unit) = HlSwipeDelete(
    HLDeleteAction.confirmed(localizedString("settings.passkeys.delete.title"), localizedString("settings.passkeys.delete.message")) { store.delete(id = passkey.id) },
    also = listOf(HLSwipeAction(localizedString("settings.passkeys.rename"), "pencil", action = rename)),
) { row ->
    HLRow(
        passkey.displayName, row,
        detail = HLRowDetail.text(localizedString("passkey.created %@", HLDateFormat.date(passkey.createdAt)), passkey.deviceLabel, passkey.lastUsedLabel),
    )
}

@Composable
private fun RenameAlert(target: PasskeyEntry, onDismiss: () -> Unit, rename: (String) -> Unit) {
    val initial = target.displayName
    var renameText by remember(target.id) { mutableStateOf(initial) }
    Alert(
        localizedString("settings.passkeys.rename.title"), isPresented = true, onDismiss,
        listOf(
            AlertButton(localizedString("settings.passkeys.rename.save"), action = { rename(renameText) }, enabled = WebAuthnKeyName.isValid(renameText)),
            AlertButton(localizedString("settings.passkeys.cancel"), ButtonRole.cancel),
        ),
    ) {
        TextField(
            localizedString("settings.passkeys.rename.field"), renameText, { renameText = it }, Modifier.hlFieldPlate(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
        )
    }
}

private val PasskeyEntry.displayName: String
    @Composable get() = name?.ifEmpty { null } ?: localizedString("Passkey")

private val PasskeyEntry.deviceLabel: String?
    @Composable get() = when (credentialDeviceType) {
        "multiDevice" -> localizedString("Synced via iCloud Keychain")
        "singleDevice" -> localizedString("Bound to this device")
        else -> null
    }

private val PasskeyEntry.lastUsedLabel: String
    @Composable get() = lastUsedAt?.let { localizedString("passkey.lastUsed %@", HLDateFormat.date(it)) } ?: localizedString("settings.passkeys.neverUsed")

// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: webPasskeyManagementURL, HLSettingsActionRow: WebSecurityRow
// inlined: PasskeyEntry, id, name, credentialDeviceType, credentialBackedUp, createdAt, lastUsedAt: models/PasskeyEntry.kt in :core
