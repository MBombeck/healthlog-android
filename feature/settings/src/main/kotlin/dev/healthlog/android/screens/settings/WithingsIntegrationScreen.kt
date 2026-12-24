package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.screens.settings.sub.ConnectedPill
import dev.healthlog.android.screens.settings.sub.IntegrationConnectedState
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task

@Composable
fun WithingsIntegrationScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.withingsIntegrationStore
    LoadOnReturn { store.loadStatus() }
    HLNavigationPage(onBack, title = "Withings") {
        SettingsRefresh({ store.loadStatus() }) {
            HLPage {
                HLCard(
                    "Withings",
                    trailing = {
                        ConnectedPill(IntegrationConnectedState.withings(store.status), store.status?.health, failed = store.error != null, form = HLBadge.Form.capsule)
                    },
                ) { ConnectionBody(container) }
            }
        }
    }
}

@Composable
private fun ConnectionBody(container: AppContainer) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    val store = container.withingsIntegrationStore
    val openURL = LocalUriHandler.current
    val connect: () -> Unit = { Task { store.openingExternalConnect { container.openConnect("withings", openURL) } } }
    val status = store.status?.takeIf { it.connected }
    if (status != null) {
        status.lastSyncedAt?.let { Text(localizedString("Last sync %@", HLDateFormat.relativeTime(it)), HLTextRole.rowSubtitle) }
        status.health?.let { health ->
            ConnectionHealthSection(health, supportedActions = ConnectionHealth.Action.entries.toSet(), isWorking = store.isWorking) { action ->
                if (action == ConnectionHealth.Action.reconnect) connect() else Task { store.resume() }
            }
        }
        HLButton(localizedString("Sync now"), systemImage = "arrow.triangle.2.circlepath", variant = HLButton.Variant.secondary, isLoading = store.isWorking) {
            Task { store.syncNow() }
        }
        IntegrationDisconnectButton("Withings") { store.disconnect() }
    } else {
        HLButton(localizedString("Connect Withings"), systemImage = "link", isLoading = store.isWorking, action = connect)
    }
    store.error?.let { RedLine(it.userFacingDescription, Modifier.testTag("settings.withings.error")) }
}

// inlined: liveBody, connectionCard, statusPill, connectionBody, beginConnect: the parts above, ConnectedPill and IntegrationParts.kt
// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: connected, not_connected, checking, HLStatusPill: ConnectedPill
// inlined: WithingsStatus, configured, lastSyncedAt, connectedAt, tokenRefreshFailed, tokenExpiresAt, scope, health: models/WithingsStatus.kt in :core
// omitted: DemoNotice, intercept: the public demo refuses a connection itself; the notice before it comes with the demo
// inlined: t_connected_2296, t_not_connected_0303, t_checking_0dfe, /api/withings/connect: ConnectedPill and openConnect
// inlined: font hlCaption 0 of 1: RedLine
