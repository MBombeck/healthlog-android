package dev.healthlog.android.screens.notifications

import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.util.localized

/** What "i" on the page explains. */
object NotificationsScreen {
    val info: HLInfoContent
        get() = HLInfoContent(
            title = localized("Notifications"),
            identifier = "notifications.info.sheet",
            sections = listOf(
                HLInfoContent.Section(
                    localized("notifications.webhook.title"),
                    listOf(localized("notifications.webhook.format.generic.footer"), localized("notifications.webhook.format.gotify.footer")),
                ),
            ),
        )
}

// omitted: focus_filter_card_title, focus_filter_card_body, focus_filter_card_footer: Android has no Focus filter an app takes part in
// omitted: NotificationDiagnosticsInfo, content: the log of the reminders says what it is by its rows, see ReminderLogScreen
