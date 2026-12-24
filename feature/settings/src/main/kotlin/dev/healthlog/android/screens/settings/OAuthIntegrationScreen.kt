package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.screens.settings.sub.ConnectedPill
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.OAuthIntegrationCore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** One service that is connected with its own sign-in: how it stands, what can be done, and an app of one's own for it. */
@Composable
fun OAuthIntegrationScreen(displayName: String, store: OAuthIntegrationCore, container: AppContainer, onBack: () -> Unit) {
    val load: suspend () -> Unit = {
        store.loadStatus()
        store.loadCredentialsStatus()
    }
    LoadOnReturn(load = load)
    HLNavigationPage(onBack, title = displayName) {
        SettingsRefresh(load) {
            HLPage {
                ConnectionCard(displayName, store, container)
                val hasOwn = store.hasOwnCredentials == true
                if (hasOwn || (!store.isRetired && store.isConnected != true)) CredentialsCard(store)
            }
        }
    }
}

@Composable
private fun ConnectionCard(displayName: String, store: OAuthIntegrationCore, container: AppContainer) = HLCard(
    localizedString("Status"),
    footer = if (store.isConnected == true || store.isRetired) null else localizedString("integration.oauth.howItWorks"),
    trailing = {
        if (store.isRetired) {
            HLStatusPill(HLStatusPill.State.Disconnected(localizedString("integration.fitbit.retired.pill")))
        } else {
            ConnectedPill(store.isConnected, store.status?.health, failed = store.error != null, form = HLBadge.Form.capsule)
        }
    },
) {
    val openURL = LocalUriHandler.current
    val connect: () -> Unit = { Task { store.openingExternalConnect { container.openConnect(store.provider.rawValue, openURL) } } }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        store.retirement?.let { FitbitRetirementNotice(it) }
        val status = store.status?.takeIf { it.connected }
        status?.lastSync?.let { Text(localizedString("Last sync %@", HLDateFormat.relativeTime(it)), HLTextRole.rowSubtitle) }
        status?.health?.takeUnless { store.isRetired }?.let { health ->
            ConnectionHealthSection(
                health, supportedActions = if (store.supportsResume) ConnectionHealth.Action.entries.toSet() else setOf(ConnectionHealth.Action.reconnect), isWorking = store.isWorking,
            ) { action -> if (action == ConnectionHealth.Action.reconnect) connect() else Task { store.resume() } }
        }
        Actions(displayName, store, isConnected = status != null, connect)
        store.lastTestResult?.let { TestResultRow(it) }
        store.error?.let { RedLine(it.userFacingDescription) }
    }
}

@Composable
private fun Actions(displayName: String, store: OAuthIntegrationCore, isConnected: Boolean, connect: () -> Unit) {
    if (!isConnected) {
        // A retired service only shows what it was.
        if (!store.isRetired) HLButton(localizedString("integration.connectProvider", displayName), systemImage = "link", isLoading = store.isWorking, action = connect)
        return
    }
    if (!store.isRetired && store.supportsManualSync) {
        HLButton(
            localizedString("integration.sync.button"), Modifier.testTag("integration.sync.button"), systemImage = "arrow.triangle.2.circlepath",
            variant = HLButton.Variant.secondary, isLoading = store.isWorking,
        ) { Task { store.syncNow() } }
        ManualSyncStatusRow(store.syncState, displayName)
    }
    if (!store.isRetired && store.supportsConnectionTest) {
        HLButton(
            localizedString("integration.test.button"), Modifier.testTag("integration.test.button"), systemImage = "checkmark.shield",
            variant = HLButton.Variant.secondary, isLoading = store.isWorking,
        ) { Task { store.testConnection() } }
    }
    IntegrationDisconnectButton(displayName) { store.disconnect() }
}

/** The name and the secret of an app of one's own at the service. The server keeps them, the page forgets the secret. */
@Composable
private fun CredentialsCard(store: OAuthIntegrationCore) = HLCard(localizedString("integration.byo.title"), subtitle = localizedString("integration.byo.subtitle")) {
    if (store.hasOwnCredentials == true) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Image("checkmark.seal.fill", foregroundStyle = HLColor.statusOK)
            Text(localizedString("integration.byo.set"), HLTextRole.prose, Modifier.weight(1f))
        }
        HLDeleteButton(
            HLDeleteButton.Form.page, HLDeleteAction.confirmed(localizedString("settings.integration.removeCredentials.confirm.title")) { store.deleteCredentials() },
            Modifier.testTag("integration.byo.remove"), title = localizedString("integration.byo.remove"), enabled = !store.isWorking,
        )
        return@HLCard
    }
    val haptics = LocalHapticFeedback.current
    var clientId by remember { mutableStateOf("") }
    var clientSecret by remember { mutableStateOf("") }
    PlateField(
        null, clientId, { clientId = it }, PlateKind.plain, Modifier.testTag("integration.byo.clientId"), prompt = localizedString("integration.byo.clientId.placeholder"),
    )
    PlateField(
        null, clientSecret, { clientSecret = it }, PlateKind.secret, Modifier.testTag("integration.byo.clientSecret"),
        prompt = localizedString("integration.byo.clientSecret.placeholder"),
    )
    HLButton(
        localizedString("integration.byo.save"), Modifier.testTag("integration.byo.save"), variant = HLButton.Variant.secondary, isLoading = store.isWorking,
        enabled = clientId.isNotBlank() && clientSecret.isNotBlank() && !store.isWorking,
    ) {
        Task {
            if (store.saveCredentials(clientId.trimmingWhitespacesAndNewlines(), clientSecret.trimmingWhitespacesAndNewlines())) {
                clientId = ""
                clientSecret = ""
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
    }
}

// inlined: liveBody, connectionCard, showsCredentialsCard, statusPill, connectionPill, connectionBody, credentialsCard, canSaveCredentials, saveCredentials, testResultRow, actions, supportedHealthActions, perform, beginConnect, HLPageLoad: the parts above, ConnectedPill and IntegrationParts.kt
// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: checkmark.circle.fill, xmark.circle.fill, integration_test_ok, integration_test_ok_latency, integration_test_failed, connected, not_connected, checking: TestResultRow and ConnectedPill
// omitted: DemoNotice, intercept: the public demo refuses a connection itself; the notice before it comes with the demo
// inlined: hlSecretEntry, t_connected_2296, t_not_connected_0303, t_checking_0dfe: PlateField and ConnectedPill
