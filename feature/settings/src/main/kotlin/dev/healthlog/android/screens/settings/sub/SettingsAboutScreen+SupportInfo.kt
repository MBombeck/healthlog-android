package dev.healthlog.android.screens.settings.sub

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.KnownServerVersion
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RecentFailureLog
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.withTimeoutOrNull

/** Puts the facts for a question to the support on the clipboard. The person reads them before anybody else does. */
@Composable
internal fun SupportCard(container: AppContainer) = HLCard(footer = localizedString("settings.about.support.footer")) {
    val context = LocalContext.current
    var isCopying by remember { mutableStateOf(false) }
    var isCopied by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLSettingsActionRow(
            localizedString("settings.about.support.copy"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("settings.about.copySupportInfo"),
            icon = "doc.on.doc", enabled = !isCopying,
        ) {
            isCopying = true
            isCopied = false
            Task {
                val text = supportInfo(container)
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("HealthLog", text))
                isCopying = false
                isCopied = true
            }
        }
        if (isCopied) Text(localizedString("settings.about.support.copied"), HLTextRole.rowSubtitle, Modifier.testTag("settings.about.supportInfoCopied"))
    }
}

/** A server that does not answer holds nobody up for longer than four seconds. */
private suspend fun supportInfo(container: AppContainer): String {
    val server = withTimeoutOrNull(4_000) { tryOrNull { container.api.fetchServerVersion() } }
    return SupportInfoReport(
        SupportInfoReport.Input(
            generatedAt = HLClock.now(),
            marketingVersion = container.environment.appVersion,
            build = container.environment.buildNumber,
            osVersion = Build.VERSION.RELEASE,
            deviceClass = Build.MODEL?.replace(' ', '-'),
            appLanguage = AppLanguage.current.rawValue,
            server = server,
            lastKnownServerVersion = container.defaults.string(forKey = KnownServerVersion.defaultsKey),
            failures = RecentFailureLog.shared.snapshot(),
            timeZone = container.settingsStore.accountTimeZoneIdentifier ?: container.settingsStore.profile?.timezone,
            modules = container.moduleGate.modules,
            ai = container.aiCapabilityGate.account,
        ),
    ).text
}

// inlined: SupportInfoCopyState, idle, copying, copied, supportCard, copySupportInfo, serverVersion, serverVersionBudget, osVersion: the parts above
// omitted: appleHealthSummary, healthKitConfig, HKServerSyncHealthSummary: the state of Health Connect, with the sync
