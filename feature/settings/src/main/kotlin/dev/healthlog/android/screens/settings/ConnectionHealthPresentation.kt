package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized

/** What the server says about a connection, in words. */
data class ConnectionHealthPresentation(val health: ConnectionHealth) {
    val pill: HLStatusPill.State
        get() = when (health.state) {
            ConnectionHealth.State.ok -> HLStatusPill.State.Connected(stateLabel)
            ConnectionHealth.State.limited, ConnectionHealth.State.degraded -> HLStatusPill.State.Warning(stateLabel)
            ConnectionHealth.State.actionRequired -> HLStatusPill.State.Error(stateLabel)
            ConnectionHealth.State.unknown -> HLStatusPill.State.Unknown(stateLabel)
        }

    val stateLabel: String
        get() = localized(
            when (health.state) {
                ConnectionHealth.State.ok -> "Connected"
                ConnectionHealth.State.limited -> "integration.health.pill.limited"
                ConnectionHealth.State.degraded -> "integration.health.pill.degraded"
                ConnectionHealth.State.actionRequired -> "integration.health.pill.actionRequired"
                ConnectionHealth.State.unknown -> "integration.health.pill.unknown"
            },
        )

    val needsAttention: Boolean
        get() = health.state == ConnectionHealth.State.degraded || health.state == ConnectionHealth.State.actionRequired
    val showsDetail: Boolean
        get() = health.state != ConnectionHealth.State.ok

    val sentenceKey: String
        get() = when (health.reason) {
            ConnectionHealth.Reason.dataArriving -> "integration.health.reason.dataArriving"
            ConnectionHealth.Reason.firstSyncPending -> "integration.health.reason.firstSyncPending"
            ConnectionHealth.Reason.planLimited -> "integration.health.reason.planLimited"
            ConnectionHealth.Reason.permissionLimited -> "integration.health.reason.permissionLimited"
            ConnectionHealth.Reason.providerErrors -> "integration.health.reason.providerErrors"
            ConnectionHealth.Reason.syncStalled -> "integration.health.reason.syncStalled"
            ConnectionHealth.Reason.noNewData -> "integration.health.reason.noNewData"
            ConnectionHealth.Reason.unexpectedSilence -> "integration.health.reason.unexpectedSilence"
            ConnectionHealth.Reason.reauthRequired -> "integration.health.reason.reauthRequired"
            ConnectionHealth.Reason.pausedAfterErrors -> "integration.health.reason.pausedAfterErrors"
            ConnectionHealth.Reason.unknown -> "integration.health.reason.unknown"
        }
    val sentence: String
        get() = localized(sentenceKey)

    /** The way out the server names, if the page has it. */
    fun action(supported: Set<ConnectionHealth.Action>): ConnectionHealth.Action? = health.action?.takeIf { it in supported }

    val unavailableLine: String?
        get() {
            val items = health.unavailable.map { it.item }.filter { it.isNotEmpty() }.ifEmpty { return null }
            return localized("integration.health.unavailable %@", LocaleFormats.current.list(items, AppLanguage.current.formattingLocale))
        }
    val sinceLine: String?
        get() = health.since?.let { localized("integration.health.since %@", HLDateFormat.dateTime(it)) }

    companion object {
        fun actionTitleKey(action: ConnectionHealth.Action): String = when (action) {
            ConnectionHealth.Action.reconnect -> "integration.health.action.reconnect"
            ConnectionHealth.Action.resume -> "integration.health.action.resume"
        }
    }
}

/** Why a connection is not well, since when, and the one button that helps. Draws nothing while all is well. */
@Composable
fun ConnectionHealthSection(
    health: ConnectionHealth, supportedActions: Set<ConnectionHealth.Action> = emptySet(), isWorking: Boolean = false, onAction: (ConnectionHealth.Action) -> Unit = {},
) {
    val presentation = ConnectionHealthPresentation(health)
    if (!presentation.showsDetail) return
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Column(Modifier.semantics(mergeDescendants = true) {}.testTag("integration.health.detail"), Arrangement.spacedBy(HLSpace.xxs)) {
            Text(presentation.sentence, HLTextRole.rowSubtitle)
            presentation.sinceLine?.let { Text(it, font = Font.hlCaption2, foregroundStyle = HLText.secondary) }
            presentation.unavailableLine?.let { Text(it, font = Font.hlCaption2, foregroundStyle = HLText.secondary) }
        }
        presentation.action(supported = supportedActions)?.let { action ->
            HLButton(
                localizedString(ConnectionHealthPresentation.actionTitleKey(action)), Modifier.testTag("integration.health.action"),
                systemImage = if (action == ConnectionHealth.Action.reconnect) "link" else "play.circle", isLoading = isWorking,
            ) { onAction(action) }
        }
    }
}

// inlined: presentation: a local value
