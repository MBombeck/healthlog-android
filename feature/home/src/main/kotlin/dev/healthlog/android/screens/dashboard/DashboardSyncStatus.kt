package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncActivityGlyph
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.SyncActivityCopy
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.SyncStateStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The clock behind the lines that say how long ago something was. */
@Composable
private fun rememberSyncClock(): Instant {
    val now by produceState(HLClock.now()) {
        while (true) {
            delay(30.seconds)
            value = HLClock.now()
        }
    }
    return now
}

/** The avatar with the one sync slot beside it. A tap opens the account, a tap on the symbol the state of the sync. */
@Composable
fun DashboardSyncAvatar(syncState: SyncStateStore, onShowProfile: () -> Unit, onToggleStatus: () -> Unit, modifier: Modifier = Modifier, avatar: @Composable () -> Unit) {
    // Held against the clock on every change, or a sync that ended just now would lie ahead of it.
    val now = maxOf(rememberSyncClock(), syncState.lastSync?.at ?: Instant.EPOCH)
    val name = localizedString("dashboard.toolbar.profile.accessibilityLabel")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        HLSyncActivityGlyph(syncState.slotGlyph(now), action = onToggleStatus)
        ContextMenu({ Button(localized("sync.activity.showStatus"), systemImage = "arrow.triangle.2.circlepath", action = onToggleStatus) }) {
            Button(onShowProfile, Modifier.testTag("dashboard.profile.avatar").semantics { contentDescription = name }) { avatar() }
        }
    }
}

/** What the sync did last and what waits, under the greeting. */
@Composable
fun DashboardSyncStatusPanel(syncState: SyncStateStore, onOpenDiagnostics: () -> Unit, modifier: Modifier = Modifier, onClose: () -> Unit) {
    val now = maxOf(rememberSyncClock(), syncState.lastSync?.at ?: Instant.EPOCH)
    val attention = syncState.attention(now)
    val spoken = SyncActivityCopy.lastSyncAccessibility(syncState.lastSync, now)
    HLCard(modifier = modifier.testTag("sync.panel")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    if (attention != null) Text(SyncActivityCopy.attention(attention), HLTextRole.factLabel, Modifier.testTag("sync.panel.attention"))
                    Text(SyncActivityCopy.lastSyncLine(syncState.lastSync, now), HLTextRole.factLabel, Modifier.testTag("sync.panel.lastSync").semantics { contentDescription = spoken })
                    // The attention line counts them already.
                    if (attention == null && syncState.pendingOutboxCount > 0) Text(localizedString("sync.status.queued %lld", syncState.pendingOutboxCount), HLTextRole.rowSubtitle)
                }
                HLDismissButton(Modifier.testTag("sync.panel.close"), action = onClose)
            }
            HLSettingsActionRow(localizedString("settings.hkdiag.nav_row"), HLSettingsActionRow.Presents.push, Modifier.testTag("sync.panel.diagnostics"), action = onOpenDiagnostics)
        }
    }
}
// inlined: stateLine, lastSyncLine, detailLines, closeButton, diagnosticsLink, caption, profileButton, toggleStatus: inside the two composables
// omitted: sync.activity.healthHeld: the health sync here counts what it holds back on its own page, the last row of the panel leads there
// inlined: showProfile, showsSyncStatus: openAccount of the doors and the state of the panel
// omitted: SettingsHKSyncDiagnosticsScreen: the page of Health Connect says it, see openHealthSync
// omitted: t_sync_activity_healthheld_f6b5: see sync.activity.healthHeld
