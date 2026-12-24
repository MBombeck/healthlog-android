package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.sub.ConnectedPill
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.NightscoutIntegrationStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** A Nightscout of one's own. The server reads it, so its address must be one the server can reach. */
@Composable
fun NightscoutIntegrationScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.nightscoutIntegrationStore
    LoadOnReturn { store.loadStatus() }
    HLNavigationPage(onBack, title = "Nightscout") {
        SettingsRefresh({ store.loadStatus() }) {
            HLPage {
                val isConnected = store.isConnected == true
                HLCard(
                    localizedString("Status"), footer = if (isConnected) null else localizedString("nightscout.formIntro"),
                    trailing = { ConnectedPill(store.isConnected, store.status?.health, failed = store.error != null, form = HLBadge.Form.capsule) },
                ) {
                    if (isConnected) ConnectedBody(store) else ConnectForm(store)
                    store.error?.let { RedLine(it.userFacingDescription) }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ConnectedBody(store: NightscoutIntegrationStore) {
    store.status?.health?.let { ConnectionHealthSection(it) }
    HLButton(
        localizedString("integration.sync.button"), Modifier.testTag("integration.sync.button"), systemImage = "arrow.triangle.2.circlepath",
        variant = HLButton.Variant.secondary, isLoading = store.isWorking,
    ) { Task { store.syncNow() } }
    ManualSyncStatusRow(store.syncState, "Nightscout")
    HLButton(
        localizedString("integration.test.button"), Modifier.testTag("settings.nightscout.testButton"), systemImage = "checkmark.shield",
        variant = HLButton.Variant.secondary, isLoading = store.isWorking,
    ) { Task { store.testConnection() } }
    store.lastTestResult?.let { TestResultRow(it) }
    IntegrationDisconnectButton("Nightscout") { store.disconnect() }
}

@Composable
private fun ConnectForm(store: NightscoutIntegrationStore) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val haptics = LocalHapticFeedback.current
    var url by remember { mutableStateOf("") }
    var accessKey by remember { mutableStateOf("") }
    var allowPrivateHost by remember { mutableStateOf(false) }
    PlateField(null, url, { url = it }, PlateKind.url, Modifier.testTag("settings.nightscout.urlField"), prompt = localizedString("nightscout.urlPlaceholder"))
    PlateField(null, accessKey, { accessKey = it }, PlateKind.secret, Modifier.testTag("settings.nightscout.tokenField"), prompt = localizedString("nightscout.tokenPlaceholder"))
    HLSettingsToggleRow(
        localizedString("nightscout.allowPrivateHost"), null, allowPrivateHost, { allowPrivateHost = it }, accessibilityID = "settings.nightscout.allowPrivateHostToggle",
    )
    HLButton(
        localizedString("Connect"), Modifier.testTag("settings.nightscout.connectButton"), isLoading = store.isWorking, enabled = url.isNotBlank() && !store.isWorking,
    ) {
        Task {
            if (store.connect(url.trimmingWhitespacesAndNewlines(), accessKey.trimmingWhitespacesAndNewlines(), allowPrivateHost)) {
                accessKey = ""
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
    }
}

// inlined: liveBody, connectionCard, isConnected, statusPill, connectionBody, connectForm, testResultRow, canConnect, connect: the parts above, ConnectedPill and TestResultRow
// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: checkmark.circle.fill, xmark.circle.fill, integration_test_ok, integration_test_ok_latency, integration_test_failed, connected, not_connected, checking, HLStatusPill, SecureField: TestResultRow, ConnectedPill and PlateField
// omitted: DemoNotice, intercept: the public demo refuses a connection itself; the notice before it comes with the demo
// inlined: hlSecretEntry, t_connected_2296, t_not_connected_0303, t_checking_0dfe: PlateField and ConnectedPill
