package dev.healthlog.android.screens.notifications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLIconTextRow
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.NotificationChannel
import dev.healthlog.android.models.NotificationChannelStatus.ChannelState
import dev.healthlog.android.models.NotificationPreferencesPayload
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The ways the server sends on, with what became of the last notification. */
@Composable
internal fun NotificationsScreenState.ChannelsCard() {
    val channels = visibleChannels(store.payload?.channels ?: return).ifEmpty { return }
    HLCard(localizedString("Channels")) { for (channel in channels) key(channel.id) { ChannelRow(channel) } }
}

@Composable
private fun NotificationsScreenState.ChannelRow(channel: NotificationChannel) {
    val resolvedState = resolveChannelState(channel)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLRow(
            title = channel.label,
            modifier = Modifier.testTag("notifications.channel.${channel.id}.state").semantics(mergeDescendants = true) {},
            detail = lastDeliveryLine(channel),
            status = if (channel.globallyEnabled) {
                HLRowStatus(resolvedState.stateLine, icon = resolvedState.glyph)
            } else {
                HLRowStatus(localizedString("notifications.channel.notEnabled"))
            },
        )
        lastFailureLine(channel)?.let { Text(it, HLTextRole.rowStatus, Modifier.testTag("notifications.channel.${channel.id}.failure")) }
        if (resolvedState.needsRetryAction) {
            val isRetrying = channel.id in store.retryingChannelIds
            HLButton(
                HLControlWord.retry.text, Modifier.testTag("notifications.channel.${channel.id}.retry"), systemImage = "arrow.clockwise",
                variant = HLButton.Variant.secondary, isLoading = isRetrying, enabled = !isRetrying,
            ) { Task { store.retry(channelId = channel.id) } }
        }
        if (channel.id in store.lastRetrySucceededIds) {
            Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                Image("checkmark.circle.fill", foregroundStyle = HLText.primary)
                Text(localizedString("Back on — the next push will be retried."), HLTextRole.rowStatus)
            }
        }
    }
}

/** The ways one sets up oneself. Mail only where the operator of the server can send it. */
@Composable
internal fun NotificationsScreenState.ServiceChannelCards() {
    if (servicesStore.showNtfyCard) NtfyChannelCard(servicesStore)
    if (servicesStore.showTelegramCard) TelegramChannelCard(servicesStore)
    WebhookChannelCard(servicesStore)
    if (emailStore.showsCard) EmailChannelCard(emailStore)
}

/** The way to preventive care, whose reminders come from here too. */
@Composable
internal fun MeasurementReminderCard(routes: NotificationsRoutes) = HLCard(localizedString("measurement.reminder.title"), layout = HLCardLayout.rows) {
    HLSettingsActionRow(
        localizedString("reminders.manage.entry"), HLSettingsActionRow.Presents.push, Modifier.testTag("NotificationsScreen.manageReminders"),
        icon = "list.bullet.clipboard", action = routes.openReminders,
    )
}

/** Per channel a switch for every event it can carry. */
@Composable
internal fun NotificationsScreenState.PreferencesCards() {
    val payload = store.payload
    if (payload != null && payload.eventTypes.isNotEmpty()) {
        val channels = visibleChannels(payload.channels)
        for (channel in channels) key(channel.id) { PreferencesCard(channel, payload, isOnlyOne = channels.size == 1) }
    } else if (store.isLoading) {
        HLCard(localizedString("Events")) { Box(Modifier.fillMaxWidth(), Alignment.Center) { ProgressView() } }
    }
}

@Composable
private fun NotificationsScreenState.PreferencesCard(channel: NotificationChannel, payload: NotificationPreferencesPayload, isOnlyOne: Boolean) {
    val visible = visibleEvents(payload)
    HLCard(if (isOnlyOne) localizedString("Events") else localizedString("Events — %@", channel.label)) {
        if (visible.isEmpty()) {
            HLIconTextRow("bell.slash", localizedString("You have turned off these notifications"), Modifier.testTag("NotificationsScreen.empty.${channel.id}"))
        }
        for (eventType in visible) key(eventType) {
            Toggle(
                payload.effectiveEnabled(channelId = channel.id, eventType = eventType),
                onChange = { Task { store.toggle(channelId = channel.id, eventType = eventType, to = it) } },
                Modifier.heightIn(min = HLLayout.rowMinHeight).testTag("notifications.event.${channel.id}.$eventType"),
                enabled = channel.enabled && channel.globallyEnabled,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    HLRowTitle(NotificationEventLocalization.title(eventType).orEmpty())
                    NotificationEventLocalization.hint(eventType)?.let { Text(it, HLTextRole.rowSubtitle) }
                }
            }
        }
    }
}

/** Whether a notification comes at all, and what came of the reminders so far. */
@Composable
internal fun NotificationsScreenState.TestPushCard(routes: NotificationsRoutes) {
    val reminders = reminders ?: return
    val canSendTestPush = rememberReminderAccess(reminders).delivers
    val haptics = LocalHapticFeedback.current
    HLCard(localizedString("Diagnostics"), footer = localizedString("notifications.test.footer")) {
        HLSettingsActionRow(
            localizedString("Send test notification"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("notifications.test"),
            icon = "paperplane.fill", enabled = canSendTestPush,
        ) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            reminders.showTest()
            showsTestConfirmation = true
        }
        if (showsTestConfirmation) {
            LaunchedEffect(Unit) {
                delay(4.seconds)
                showsTestConfirmation = false
            }
        }
        AnimatedVisibility(showsTestConfirmation, enter = EnterTransition.None, exit = fadeOut(hlAnimation(tween(300, easing = EaseOut)))) {
            Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm), Alignment.Top) {
                Image("checkmark.circle.fill", foregroundStyle = HLText.primary)
                Text(localizedString("Notification sent — should appear shortly"), HLTextRole.rowTitle)
            }
        }
        HLSettingsActionRow(
            localizedString("android.reminders.log.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("notifications.diagnostics.entry"),
            icon = "stethoscope", action = routes.openLog,
        )
    }
}

@Composable
internal fun NotificationsScreenState.SystemSettingsCard() {
    val reminders = reminders ?: return
    val context = LocalContext.current
    HLCard(localizedString("System Settings"), layout = HLCardLayout.rows) {
        HLSettingsActionRow(localizedString("Open System Settings"), HLSettingsActionRow.Presents.external, Modifier.testTag("notifications.systemSettings"), icon = "gear") {
            context.startActivity(reminders.notificationSettings())
        }
    }
}

// MARK: - Logic

/** The push of a browser means nothing on a phone. The rest in a fixed order. */
internal fun visibleChannels(all: List<NotificationChannel>): List<NotificationChannel> =
    all.filter { it.type != "WEB_PUSH" }.sortedWith(compareBy({ channelRank(it.type) }, { it.label }))

private fun channelRank(type: String): Int = when (type) {
    "APNS" -> 0
    "TELEGRAM" -> 1
    "NTFY" -> 2
    "WEBHOOK" -> 3
    "EMAIL" -> 4
    else -> 100
}

internal fun visibleEvents(payload: NotificationPreferencesPayload): List<String> = NotificationEventLocalization.listed(payload.eventTypes)

/** Null until the server has said how the channel does. */
internal fun NotificationsScreenState.lastDeliveryLine(channel: NotificationChannel): String? {
    val status = store.channelStatus(id = channel.id) ?: return null
    status.lastSuccessAt?.let { return localized("Last delivered %@", CompactRelativeDate.string(from = it)) }
    status.lastFailureAt?.let { return localized("Last error %@", CompactRelativeDate.string(from = it)) }
    return localized("No delivery yet")
}

/** Why it stopped, only while it stands still. */
internal fun NotificationsScreenState.lastFailureLine(channel: NotificationChannel): String? {
    val status = store.channelStatus(id = channel.id) ?: return null
    if (!resolveChannelState(channel).needsRetryAction) return null
    val raw = (status.disabledReason ?: status.lastFailureReason)?.ifEmpty { null } ?: return null
    return localized("notifications.channel.failureReason %@", NotificationFailureReason.label(raw))
}

/** What the server says now, else the switch it sent with the list. */
internal fun NotificationsScreenState.resolveChannelState(channel: NotificationChannel): ResolvedChannelState {
    if (!channel.globallyEnabled) return ResolvedChannelState("exclamationmark.triangle.fill", localized("Disabled globally"), needsRetryAction = false)
    val paused = { ResolvedChannelState("circle", localized("Channel paused"), needsRetryAction = false) }
    val byTheList = { if (channel.enabled) ResolvedChannelState.activeState else paused() }
    return when (store.channelStatus(id = channel.id)?.state) {
        ChannelState.active -> ResolvedChannelState.activeState
        ChannelState.autoDisabled -> ResolvedChannelState("exclamationmark.circle.fill", localized("Channel disabled automatically"), needsRetryAction = true)
        ChannelState.sendingPaused -> ResolvedChannelState("pause.circle.fill", localized("Channel paused"), needsRetryAction = true)
        ChannelState.manuallyDisabled -> ResolvedChannelState("circle", localized("Channel disabled"), needsRetryAction = false)
        ChannelState.unknown, null -> byTheList()
    }
}

// omitted: TestPushVariant, standard, moodReminder: there is one test, on the channel a dose uses
// omitted: NotificationDiagnosticsScreen: the log of the reminders stands in its place, see ReminderLogScreen
// omitted: menu, menuTitle, HLSettingsRow, t_pick_a_test_variant_the_banner_appears_w_5609: one test needs no menu
// omitted: t_re_enables_the_paused_channel_39e5: a hint read aloud, TalkBack reads the name of the action
// inlined: confirmationRow, emptyEventsRow, eventToggleRow, retryButton, retrySuccessRow: drawn where they stand
// omitted: t_advanced_diagnostics_6a0c: the row leads to the log of the reminders and has its name
// inlined: initializeStore: rememberPageStore and the first load in NotificationsScreen
// inlined: refreshSystemStatus: rememberReminderAccess, whenever the app comes back
// inlined: sendTestNotification: LocalReminders.showTest
// inlined: openSystemSettings: SystemSettingsCard and rememberReminderFix
// omitted: assertForegroundDelegateInstalled: Android shows a notification also while the app is in front
// omitted: notifications_channel_state_inactive, notifications_channel_state_autodisabled, notifications_channel_state_paused: read aloud in place of the state; the line itself is read here
// omitted: HLSpace.xxs 1 of 2, role rowSubtitle 1 of 2: the line that names the kind of test; there is one test
