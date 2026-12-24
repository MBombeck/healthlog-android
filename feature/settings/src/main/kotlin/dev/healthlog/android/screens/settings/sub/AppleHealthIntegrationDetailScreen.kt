package dev.healthlog.android.screens.settings.sub

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.screens.settings.LoadOnReturn
import dev.healthlog.android.screens.settings.RedLine
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull

object AppleHealthIntegrationDetailScreen {
    /** The name of the place the values come from. A brand, the same in every language. */
    const val name = "Health Connect"

    /** Null while nobody has looked yet. */
    fun isConnected(progress: HealthSyncProgress?): Boolean? = progress?.let { it.isConnected && it.problem == null }

    /** Whether "Connect" is the way on. An app that is too old connects nothing. */
    fun offersConnect(progress: HealthSyncProgress?): Boolean = isConnected(progress) == false && progress?.problem != HealthSyncProgress.Problem.appTooOld

    /** The history is with the server. Before the first run nobody can say so. */
    fun isHistoryFinished(progress: HealthSyncProgress): Boolean = progress.lastSuccessAt != null && !progress.isFirstImport

    /** Swift: `.stalled`. The last run did not get through, and something of the history is still out. */
    fun isHistoryStalled(progress: HealthSyncProgress): Boolean = progress.isHeldUp && !progress.isRunning && !isHistoryFinished(progress)

    /** Only the run that brings the history. The hourly one is none of this card's. */
    fun isHistoryRunning(progress: HealthSyncProgress): Boolean = progress.isRunning && progress.isFirstImport

    /** The key of the name of a group. */
    fun title(`for`: HealthSync.Group.Kind): String = when (`for`) {
        HealthSync.Group.Kind.activity -> "setup.areas.activity"
        HealthSync.Group.Kind.body -> "android.health.group.body"
        HealthSync.Group.Kind.sleep -> "categories.sleep"
        HealthSync.Group.Kind.nutrition -> "onboarding.healthkit.row.nutrition"
        HealthSync.Group.Kind.cycle -> "health.permissions.group.cycle"
    }
}

/**
 * What this phone gives the account from Health Connect: whether it is
 * connected, how far the history is, and what of it goes out. [onConnect] asks
 * the person; whether that is under way and what became of it is told from
 * outside, because the page can be gone while somebody is in the browser.
 */
@Composable
fun AppleHealthIntegrationDetailScreen(sync: HealthSync, isRequesting: Boolean, hasFailed: Boolean, onConnect: suspend () -> Unit, onBack: () -> Unit) {
    val progress by remember(sync) { sync.progress }.collectAsStateWithLifecycle(null)
    // Null until the phone has said it.
    var groups by remember { mutableStateOf<List<HealthSync.Group>?>(null) }
    var groupsFailed by remember { mutableStateOf(false) }
    var isHistoryLimited by remember { mutableStateOf(false) }
    suspend fun loadAccess() {
        if (AppleHealthIntegrationDetailScreen.isConnected(progress) != true) {
            groups = null
            return
        }
        val read = tryOrNull { sync.groups() }
        // What is there already stays when a later look fails.
        groupsFailed = read == null && groups == null
        if (read != null) groups = read
        isHistoryLimited = tryOrNull { sync.isHistoryLimited() } == true
    }
    val context = LocalContext.current
    LoadOnReturn(AppleHealthIntegrationDetailScreen.isConnected(progress)) { loadAccess() }
    HLNavigationPage(onBack, title = AppleHealthIntegrationDetailScreen.name) {
        SettingsRefresh({ loadAccess() }) {
            AppleHealthCards(
                progress, groups, groupsFailed, isHistoryLimited, handsOver = sync.isSyncAppInstalled(), isRequesting, hasFailed,
                onConnect = { Task { onConnect() } }, onSyncNow = { sync.syncNow() }, onStop = { sync.stop() },
                onSwitch = { kind, isOn ->
                    // The switch moves at once. Health Connect asks only for what is new to it.
                    groups = groups?.map { if (it.kind == kind) it.copy(isOn = isOn) else it }
                    Task {
                        sync.setGroup(kind, isOn)
                        if (isOn) onConnect()
                        loadAccess()
                    }
                },
                // Without Health Connect on the phone the row leads to where it is installed.
                onAccess = { context.startFirst(listOf(sync.settingsPage()) + sync.storePages()) },
            )
        }
    }
}

private fun Context.startFirst(pages: List<Intent>) {
    for (page in pages) {
        try {
            startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            continue
        }
    }
}

@Composable
internal fun AppleHealthCards(
    progress: HealthSyncProgress?,
    /** Null while nobody has looked yet, or when [groupsFailed]. */
    groups: List<HealthSync.Group>?,
    groupsFailed: Boolean,
    isHistoryLimited: Boolean,
    handsOver: Boolean,
    isRequesting: Boolean,
    hasFailed: Boolean,
    onConnect: () -> Unit,
    onSyncNow: suspend () -> Unit,
    onStop: suspend () -> Unit,
    onSwitch: (HealthSync.Group.Kind, Boolean) -> Unit,
    onAccess: () -> Unit,
) = HLPage {
    val isConnected = AppleHealthIntegrationDetailScreen.isConnected(progress) == true
    ConnectionCard(progress, isHistoryLimited = isConnected && isHistoryLimited, handsOver, isRequesting, hasFailed, onConnect, onSyncNow)
    if (isConnected && progress != null) HistoryCatchUpCard(progress, onStart = onSyncNow, onStop = onStop)
    // A loaded list without a single group would be a title with nothing under it.
    if (isConnected && groups?.isEmpty() != true) DataTypesCard(groups, groupsFailed, onSwitch)
    HLCard(localizedString("settings.applehealth.transparency.title")) {
        // Where the person allows and takes back every single kind of value.
        HLSettingsActionRow(
            localizedString("health.permissions.nav_row"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.integrations.healthAccessRow"), action = onAccess,
        )
    }
}

@Composable
private fun ConnectionCard(
    progress: HealthSyncProgress?, isHistoryLimited: Boolean, handsOver: Boolean, isRequesting: Boolean, hasFailed: Boolean, onConnect: () -> Unit, onSyncNow: suspend () -> Unit,
) = HLCard(
    AppleHealthIntegrationDetailScreen.name,
    trailing = { ConnectedPill(AppleHealthIntegrationDetailScreen.isConnected(progress), form = HLBadge.Form.capsule) },
) {
    val lastSuccessAt = progress?.lastSuccessAt
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        Text(
            if (lastSuccessAt != null) localizedString("Last synced: %@", HLDateFormat.relativeTime(lastSuccessAt)) else localizedString("Not synced yet"),
            HLTextRole.footnote,
        )
        if (isHistoryLimited) {
            Row(Modifier.testTag("settings.integrations.appleHealth.limitedHistory"), Arrangement.spacedBy(HLSpace.xs)) {
                Image("clock.arrow.circlepath", Modifier.clearAndSetSemantics {}, Font.hlCaption, HLText.tertiary)
                Text(localizedString("android.health.history.limited"), HLTextRole.footnote)
            }
        }
        progress?.problem?.let { Text(it.message, HLTextRole.footnote, Modifier.testTag("settings.integrations.appleHealth.problem")) }
        if (AppleHealthIntegrationDetailScreen.offersConnect(progress)) {
            // What is about to happen, so nobody is surprised by it.
            if (progress?.needsBrowser == true) Text(localizedString("android.health.browser.text"), HLTextRole.footnote)
            if (handsOver) Text(localizedString("android.health.syncApp.text"), HLTextRole.footnote)
            HLButton(
                localizedString("Connect to Apple Health"), Modifier.testTag("settings.integrations.connectAppleHealth"), systemImage = "heart.fill", isLoading = isRequesting,
                action = onConnect,
            )
            if (hasFailed) RedLine(localizedString("onboarding.permission.healthKit.failed"), Modifier.testTag("settings.integrations.appleHealth.failed"))
        }
        if (AppleHealthIntegrationDetailScreen.isConnected(progress) == true) {
            HLButton(
                localizedString("Sync now"), Modifier.testTag("settings.integrations.appleHealthManualSync"), systemImage = "arrow.triangle.2.circlepath",
                variant = HLButton.Variant.secondary, isLoading = progress?.isRunning == true,
            ) { Task { onSyncNow() } }
        }
    }
}

/** How far the older history is. New values go first, it follows by itself. */
@Composable
private fun HistoryCatchUpCard(progress: HealthSyncProgress, onStart: suspend () -> Unit, onStop: suspend () -> Unit) = HLCard(localizedString("settings.applehealth.history.title")) {
    var wasStopped by rememberSaveable { mutableStateOf(false) }
    val isRunning = AppleHealthIntegrationDetailScreen.isHistoryRunning(progress)
    val isFinished = AppleHealthIntegrationDetailScreen.isHistoryFinished(progress)
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        Text(historyText(progress, wasStopped && !isRunning), Modifier.testTag("settings.applehealth.history.status"), Font.hlBody, HLText.secondary)
        if (isRunning && progress.total > 0) ProgressView(progress.done.toDouble() / progress.total)
        if (!isFinished) {
            Text(localizedString("settings.applehealth.history.note"), HLTextRole.footnote)
            HLButton(
                if (isRunning) localizedString("settings.applehealth.history.stop") else localizedString("settings.applehealth.history.sync_all"),
                Modifier.testTag("settings.applehealth.history.syncAll"),
                systemImage = if (isRunning) "stop.circle" else "arrow.down.circle", variant = HLButton.Variant.secondary,
            ) {
                wasStopped = isRunning
                Task { if (isRunning) onStop() else onStart() }
            }
        }
    }
}

@Composable
private fun historyText(progress: HealthSyncProgress, wasStopped: Boolean): String = when {
    AppleHealthIntegrationDetailScreen.isHistoryFinished(progress) -> localizedString("settings.applehealth.history.complete")
    AppleHealthIntegrationDetailScreen.isHistoryStalled(progress) -> localizedString("settings.applehealth.history.stalled")
    wasStopped -> localizedString("settings.applehealth.history.cancelled")
    progress.total == 0 -> localizedString(if (AppleHealthIntegrationDetailScreen.isHistoryRunning(progress)) "settings.applehealth.history.running" else "settings.applehealth.history.unknown")
    else -> {
        val count = localizedString("settings.applehealth.history.progress %lld %lld", progress.done, progress.total)
        if (AppleHealthIntegrationDetailScreen.isHistoryRunning(progress)) count + "\n" + localizedString("settings.applehealth.history.running") else count
    }
}

/** What goes out, by groups. Health Connect itself asks for every single kind. */
@Composable
private fun DataTypesCard(groups: List<HealthSync.Group>?, hasFailed: Boolean, onChange: (HealthSync.Group.Kind, Boolean) -> Unit) = HLCard(localizedString("Apple Health data types")) {
    if (groups == null) {
        if (hasFailed) {
            RedLine(localizedString("settings.applehealth.routes.error.load"), Modifier.testTag("settings.integrations.appleHealth.dataTypes.failed"))
        } else {
            CenteredProgress(Modifier.padding(vertical = HLSpace.sm).testTag("settings.integrations.appleHealth.dataTypes.loading"))
        }
        return@HLCard
    }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        for (group in groups) {
            HLSettingsToggleRow(
                localizedString(AppleHealthIntegrationDetailScreen.title(group.kind)),
                // Switched on, and still nothing comes: Health Connect lets none of it be read.
                description = if (group.isOn && !group.isAllowed) localizedString("health.permissions.status.denied") else null,
                isOn = group.isOn, onChange = { onChange(group.kind, it) },
                accessibilityID = "settings.integrations.appleHealth.dataType.${group.kind.name}",
            )
        }
    }
}

// inlined: connectionCard, limitedHistoryRow, noticeRow, appleHealthPill, appleHealthBody, syncStateCaption, transparencyCard, historyCard, dataTypesCard, dataTypeRow: the parts above
// omitted: writeBackNoticeRow: nothing is written into Health Connect yet
// omitted: serverHealthLine: speaks of the iPhones of the account
// omitted: settings_hkdiag_nav_row, settings.integrations.hkDiagnosticsRow, SettingsHKSyncDiagnosticsScreen: counts what HealthKit handed over, kind by kind; what holds this sync back stands in the first card and on the start page
// inlined: SettingsHealthAccessScreen: Health Connect has that page itself
// omitted: directionLabel: every kind is only read
// omitted: specialSyncsCard, ecgSyncToggle, moodSyncToggle, medicationSyncToggle: Health Connect knows neither an ECG nor a mood nor a medication; the cycle is a group above
