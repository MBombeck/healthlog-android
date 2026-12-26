package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.designsystem.rememberAskingBack
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.WhoopIntegrationStore
import dev.healthlog.android.stores.WhoopIntegrationStore.WhoopStage
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/**
 * The Client ID and the secret beside it. It stays with its page while another
 * tab is in front, and only in memory: the state the system saves is written
 * to the storage of the phone.
 */
@Stable
private class WhoopDraft {
    var name by mutableStateOf("")
    var secret by mutableStateOf("")
}

/** WHOOP asks for a developer app of one's own. The page goes from its keys to the sign-in to the running connection. */
@Composable
fun WhoopIntegrationScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.whoopIntegrationStore
    val draft = rememberPageStore("credentials") { WhoopDraft() }
    LoadOnReturn { store.loadStatus() }
    val save = if (store.stage != WhoopStage.needsCredentials) {
        HLSheetAction.none
    } else {
        HLSheetAction.save(isEnabled = draft.name.isNotBlank() && draft.secret.isNotBlank() && !store.isWorking) {
            store.saveCredentials(draft.name.trim(), draft.secret.trim())
            if (store.error == null) draft.secret = ""
            false
        }
    }
    // Typed keys nobody saved yet.
    val back = rememberAskingBack(store.stage == WhoopStage.needsCredentials && (draft.name.isNotBlank() || draft.secret.isNotBlank()), onBack)
    HLNavigationPage(back, title = "WHOOP", trailing = { HlConfirmBar(save, identifier = "settings.whoop.saveCredentialsButton") }) {
        SettingsRefresh({ store.loadStatus() }) {
            HLPage {
                HLCard(localizedString("Status"), trailing = { StatusPill(store) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                        statusSubtitle(store)?.let { Text(it, HLTextRole.rowSubtitle) }
                        if (store.stage == WhoopStage.connected) store.status?.health?.let { ConnectionHealthSection(it) }
                        when (store.stage) {
                            WhoopStage.loading -> Unit
                            WhoopStage.needsCredentials -> CredentialsFields(draft)
                            WhoopStage.needsConnect -> {
                                HLButton(localizedString("Connect WHOOP"), Modifier.testTag("settings.whoop.connectButton"), systemImage = "link", isLoading = store.isWorking) {
                                    Task { store.connect() }
                                }
                                RemoveCredentialsRow(store)
                            }
                            WhoopStage.tokenExpired, WhoopStage.connected -> ConnectedActions(store)
                        }
                        store.error?.let { RedLine(mappedErrorMessage(it), Modifier.testTag("settings.whoop.error")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(store: WhoopIntegrationStore) {
    val state = when (store.stage) {
        WhoopStage.loading -> if (store.error == null) HLStatusPill.State.Unknown(localizedString("Checking")) else return
        WhoopStage.needsCredentials -> HLStatusPill.State.Disconnected(localizedString("Not configured"))
        WhoopStage.needsConnect -> HLStatusPill.State.Disconnected(localizedString("Not connected"))
        WhoopStage.tokenExpired -> HLStatusPill.State.Error(localizedString("Reconnect needed"))
        WhoopStage.connected -> store.status?.health?.let { ConnectionHealthPresentation(it).pill } ?: HLStatusPill.State.Connected(localizedString("Connected"))
    }
    HLStatusPill(state)
}

@Composable
private fun statusSubtitle(store: WhoopIntegrationStore): String? = when (store.stage) {
    WhoopStage.loading, WhoopStage.needsCredentials -> null
    WhoopStage.needsConnect -> localizedString("whoop.status.credentialsSaved")
    WhoopStage.tokenExpired -> store.status?.health?.let { ConnectionHealthPresentation(it).sentence } ?: localizedString("Your WHOOP authorization expired — sync is paused.")
    WhoopStage.connected -> localizedString("Last sync %@", store.status?.lastSyncedAt?.let { HLDateFormat.relativeTime(it) } ?: "—")
}

@Composable
private fun CredentialsFields(draft: WhoopDraft) {
    Text(
        localizedString(
            "Create a WHOOP developer app at developer.whoop.com, then paste its Client ID and Client Secret here. They are stored encrypted on your server and never on this iPhone.",
        ),
        HLTextRole.rowSubtitle,
    )
    PlateField(null, draft.name, { draft.name = it }, PlateKind.plain, Modifier.testTag("settings.whoop.clientIdField"), prompt = localizedString("Client ID"))
    PlateField(null, draft.secret, { draft.secret = it }, PlateKind.secret, Modifier.testTag("settings.whoop.clientSecretField"), prompt = localizedString("Client Secret"))
}

@Composable
private fun ConnectedActions(store: WhoopIntegrationStore) {
    val status = store.status
    if (status?.needsReconnect == true) {
        HLButton(localizedString("Reconnect WHOOP"), Modifier.testTag("settings.whoop.reconnectButton"), systemImage = "link", isLoading = store.isWorking) {
            Task { store.connect() }
        }
    }
    if (store.isRateLimitParked) {
        // The health line above says it already, where the server sends one.
        if (status?.health == null) {
            Notice("pause.circle.fill", HLColor.statusBad, localizedString("WHOOP rate-limited the connection and paused syncing. Resume to continue."))
        }
        HLButton(
            localizedString("Resume sync"), Modifier.testTag("settings.whoop.resumeButton"), systemImage = "play.circle", variant = HLButton.Variant.secondary,
            isLoading = store.isWorking,
        ) { Task { store.resume() } }
    }
    status?.scope?.ifEmpty { null }?.let { HLSettingsStatRow(localizedString("Scope"), it) }
    HLButton(
        localizedString("Sync now"), Modifier.testTag("settings.whoop.syncButton"), systemImage = "arrow.triangle.2.circlepath", variant = HLButton.Variant.secondary,
        isLoading = store.isWorking,
    ) { Task { store.syncNow() } }
    HLButton(
        localizedString("Test connection"), Modifier.testTag("settings.whoop.testButton"), systemImage = "checkmark.shield", variant = HLButton.Variant.secondary,
        isLoading = store.isWorking,
    ) { Task { store.testConnection() } }
    store.lastTestResult?.takeIf { it.ok }?.let { result ->
        val ms = result.latencyMs
        Notice(
            "checkmark.seal.fill", HLColor.statusOK, if (ms == null) localizedString("Connection OK") else localizedString("Connection OK · %@ ms", ms),
            Modifier.testTag("settings.whoop.testOk"),
        )
    }
    IntegrationDisconnectButton("WHOOP", identifier = "settings.whoop.disconnectButton") { store.disconnect() }
    RemoveCredentialsRow(store)
}

@Composable
private fun Notice(icon: String, tint: Color, text: String, modifier: Modifier = Modifier) =
    Row(modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xs)) {
        Image(icon, font = Font.hlIcon(HLIconSize.sm), foregroundStyle = tint)
        Text(text, HLTextRole.rowSubtitle, Modifier.weight(1f))
    }

@Composable
private fun RemoveCredentialsRow(store: WhoopIntegrationStore) = HLDeleteButton(
    HLDeleteButton.Form.row, HLDeleteAction.confirmed(localizedString("settings.integration.removeCredentials.confirm.title")) { store.removeCredentials() },
    Modifier.testTag("settings.whoop.removeCredentialsButton"), title = localizedString("Remove credentials"), enabled = !store.isWorking,
)

/** The server's codes for WHOOP in words that say what to do. */
private fun mappedErrorMessage(error: HLError): String = when ((error as? HLError.Server)?.code) {
    "not_configured" -> localized("Save your WHOOP credentials before testing.")
    "credentials_rejected" -> localized("WHOOP rejected these credentials. Check the Client ID and Secret.")
    "rate_limited", "rate_limited_self" -> localized("WHOOP is rate-limiting requests. Try again in a moment.")
    "upstream_error" -> localized("WHOOP returned an error. Try again later.")
    "connection_failed" -> localized("Couldn't reach WHOOP. Check your connection and retry.")
    "timeout" -> localized("WHOOP took too long to respond. Try again.")
    else -> error.userFacingDescription
}

// inlined: liveBody, connectionCard, connectionBody, stageContent, saveCredentialsAction, canSaveCredentials, saveCredentials, connectActions, connectedActions, rateLimitedParkedNotice, testOkRow, testOkText, detailRow, credentialsFields, removeCredentialsRow: the parts above
// inlined: refresh, haptic, hlRefresh, SecureField: SettingsRefresh, PlateField
// inlined: hlSecretEntry: PlateField
// inlined: HLSpace.md 1 of 3: the buttons stand in the column of the card, which has the same gap
// inlined: HLIconSize.sm 1 of 2: Notice draws both lines
