package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLIdentifierText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ApiTokenDTO
import dev.healthlog.android.models.McpConnectionDTO
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.repositories.McpRepository
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.screens.settings.messageTint
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.McpStore
import dev.healthlog.android.stores.StepUpRetry
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import java.time.Instant

/** Which assistants outside read this record, and the keys they do it with. */
@Composable
fun SettingsMcpScreen(container: AppContainer, onBack: () -> Unit) {
    val security = container.accountSecurityStore
    val store = rememberPageStore("mcp") { McpStore(McpRepository(container.api), proofUpFront = { McpStore.resolveProofUpFront(security) }) }
    var showModuleError by remember { mutableStateOf(false) }
    LaunchedEffect(store) { store.load() }
    HLNavigationPage(onBack, title = localizedString("MCP connector")) {
        HLPage {
            EnableCard(container, store) { showModuleError = true }
            store.error?.let { error ->
                HLCard(localizedString("Something went wrong")) {
                    Text(error, Modifier.testTag("settings.mcp.error"), Font.hlFootnote, StepUpRetry.messageTint(`for` = error))
                }
            }
            ConnectionsCard(store)
            TokensCard(container, store)
            HLCard(localizedString("What an assistant can see")) { Text(localizedString("settings.mcp.scope.body"), HLTextRole.factLabel) }
        }
    }
    HlAcknowledgeAlert(localizedString("Could not update modules. Please try again."), showModuleError, { showModuleError = false })
}

@Composable
private fun EnableCard(container: AppContainer, store: McpStore, failed: () -> Unit) = HLCard(localizedString("Connector status")) {
    val gate = container.moduleGate
    var moduleInFlight by remember { mutableStateOf(false) }
    HLSettingsToggleRow(
        localizedString("Enable MCP connector"), localizedString("External assistants can connect with a valid credential."), gate.isEnabled(ModuleKey.mcp),
        { enabled ->
            if (!moduleInFlight) {
                moduleInFlight = true
                Task {
                    val ok = gate.setEnabled(ModuleKey.mcp, enabled = enabled)
                    moduleInFlight = false
                    if (ok) store.load() else failed()
                }
            }
        },
        isBusy = moduleInFlight, isEnabled = !moduleInFlight, accessibilityID = "settings.mcp.toggle",
    )
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Text(localizedString("Endpoint"), font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLText.tertiary)
        HLIdentifierText(
            container.configuredServer.baseURL?.appendingPathComponent("mcp")?.absoluteString ?: "/mcp", Modifier.testTag("settings.mcp.endpoint"),
            style = Font.TextStyle.footnote, monospaced = true,
        )
    }
}

@Composable
private fun ConnectionsCard(store: McpStore) = HLCard(localizedString("Connected assistants")) {
    when {
        store.isLoading && store.connections.isEmpty() -> CenteredProgress(controlSize = ControlSize.small)
        store.connections.isEmpty() -> HLEmptyNote(localizedString("No assistant is connected."), Modifier.testTag("settings.mcp.connections.empty"))
        else -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            for (connection in store.connections) {
                key(connection.id) { McpConnectionRow(connection, isRevoking = connection.id in store.revoking) { store.revokeConnection(id = connection.id) } }
            }
        }
    }
}

@Composable
private fun TokensCard(container: AppContainer, store: McpStore) {
    var showMintSheet by remember { mutableStateOf(false) }
    HLCard(localizedString("Connector tokens"), subtitle = localizedString("For assistants you connect manually.")) {
        when {
            store.isLoading && store.tokens.isEmpty() -> CenteredProgress(controlSize = ControlSize.small)
            store.activeTokens.isEmpty() -> HLEmptyNote(localizedString("No connector tokens."), Modifier.testTag("settings.mcp.tokens.empty"))
            else -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                for (entry in store.activeTokens) {
                    key(entry.id) { ApiTokenRow(entry, isRevoking = entry.id in store.revoking, revokeIdentifier = "settings.mcp.tokens.revoke") { store.revokeToken(id = entry.id) } }
                }
            }
        }
        if (container.moduleGate.isEnabled(ModuleKey.mcp)) {
            HLSettingsActionRow(
                localizedString("Create token"), HLSettingsActionRow.Presents.create, Modifier.testTag("settings.mcp.tokens.create"), enabled = !store.isMinting,
            ) { showMintSheet = true }
        }
    }
    Sheet(showMintSheet, { showMintSheet = false }) { McpTokenMintSheet(container, store) }
    // One sheet follows the other: the secret waits until the form is gone.
    Sheet(store.freshToken.takeUnless { showMintSheet }, store::clearFreshToken) { McpTokenRevealSheet(it) }
}

@Composable
private fun McpConnectionRow(connection: McpConnectionDTO, isRevoking: Boolean, onRevoke: suspend () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    val scopeText = connection.scopeTokens.joinToString(", ").ifEmpty { localizedString("Unknown scope") }
    HLRow(
        connection.displayName, detail = HLRowDetail.text(scopeText, lastUsedText(connection.lastUsedAt)),
        status = if (connection.grantsWrite) HLRowStatus(localizedString("Can also write"), icon = "square.and.pencil", tone = HLBadge.Tone.warning) else null,
    )
    if (isRevoking) {
        ProgressView(controlSize = ControlSize.small)
    } else {
        HLDeleteButton(
            HLDeleteButton.Form.row, SettingsRevokeAction.connection(perform = onRevoke), Modifier.testTag("settings.mcp.connections.revoke"), title = localizedString("Revoke"),
        )
    }
}

@Composable
fun ApiTokenRow(entry: ApiTokenDTO, isRevoking: Boolean, revokeIdentifier: String, onRevoke: suspend () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    HLRow(entry.displayName, detail = HLRowDetail.text(entry.permissions.joinToString(", "), createdText(entry.createdAt), lastUsedText(entry.lastUsedAt)), status = status(entry))
    if (isRevoking) {
        ProgressView(controlSize = ControlSize.small)
    } else if (entry.isLive()) {
        HLDeleteButton(HLDeleteButton.Form.row, SettingsRevokeAction.token(perform = onRevoke), Modifier.testTag(revokeIdentifier), title = localizedString("Revoke"))
    }
}

@Composable
private fun status(entry: ApiTokenDTO): HLRowStatus? = when {
    !entry.isLive() -> HLRowStatus(localizedString(if (entry.revoked) "Revoked" else "Expired"))
    entry.grantsWrite -> HLRowStatus(localizedString("Can also write"), icon = "square.and.pencil", tone = HLBadge.Tone.warning)
    else -> null
}

@Composable
private fun createdText(date: Instant?): String =
    if (date == null) localizedString("Created recently") else localizedString("passkey.created %@", HLDateFormat.date(date))

@Composable
private fun lastUsedText(date: Instant?): String =
    if (date == null) localizedString("Never used") else localizedString("passkey.lastUsed %@", HLDateFormat.date(date))

/** Ends an access. It is no deletion of data, so it has a sign and words of its own. */
object SettingsRevokeAction {
    const val symbol = "xmark.circle"

    @Composable
    fun session(perform: suspend () -> Unit): HLDeleteAction = HLDeleteAction.confirmed(
        localizedString("sessions.revoke.confirmTitle"), localizedString("sessions.revoke.confirmBody"), localizedString("sessions.revoke.confirmAction"), symbol, perform,
    )

    @Composable
    fun connection(perform: suspend () -> Unit): HLDeleteAction = HLDeleteAction.confirmed(
        localizedString("Disconnect this assistant?"),
        localizedString("It loses access to your health record immediately, including any refresh it holds. You can connect it again later."),
        localizedString("Disconnect"), symbol, perform,
    )

    @Composable
    fun token(perform: suspend () -> Unit): HLDeleteAction = HLDeleteAction.confirmed(
        localizedString("Revoke this token?"), localizedString("Anything using this token stops working immediately. This can't be undone."),
        localizedString("Revoke token"), symbol, perform,
    )

    @Composable
    fun shareLink(perform: suspend () -> Unit): HLDeleteAction = HLDeleteAction.confirmed(
        localizedString("Revoke this share link?"), localizedString("The doctor will lose access immediately. This can't be undone."),
        localizedString("Revoke link"), symbol, perform,
    )
}

// inlined: connectedBody, enableCard, errorCard, connectionsCard, tokensCard, infoCard, loadingRow, isModuleOn, endpointText, setModule: the parts above
