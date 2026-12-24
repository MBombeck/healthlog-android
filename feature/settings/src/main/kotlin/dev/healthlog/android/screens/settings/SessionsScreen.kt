package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.models.auth.SessionEntry
import dev.healthlog.android.screens.settings.sub.SettingsRevokeAction
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SessionsStore

/** Where the account is signed in. One can be ended alone, or all of them at once. */
@Composable
fun SessionsScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.sessionsStore
    LaunchedEffect(Unit) { store.load() }
    HLNavigationPage(onBack, title = localizedString("sessions.title")) {
        SettingsRefresh({ store.load() }) {
            HLForm {
                Section(header = { HLSectionHeader(localizedString("sessions.section.browser")) }) {
                    when {
                        store.isLoading && store.sessions.isEmpty() -> CenteredProgress()
                        store.sessions.isEmpty() -> HLEmptyNote(localizedString("sessions.empty.title"), Modifier.testTag("sessions.emptyState"))
                        else -> for (session in store.sessions) key(session.id) { SessionRow(store, session) }
                    }
                }
                SignOutEverywhereSection(store)
            }
        }
    }
    HlAcknowledgeAlert(localizedString("sessions.signOutAll.doneTitle"), store.lastRevokedOthersCount, store::clearRevokedOthersConfirmation) {
        SignOutEverywhereCopy.doneMessage(store)
    }
    HlAcknowledgeAlert(localizedString("Error"), store.error, store::clearError) { it.userFacingDescription }
}

@Composable
private fun SessionRow(store: SessionsStore, session: SessionEntry) = HlSwipeDelete(SettingsRevokeAction.session { store.revoke(id = session.id) }) { row ->
    HLRowLayout(
        session.device, row.testTag("sessions.row"), HLRowDetail.text(session.locationLine, activityCaption(session)),
        trailing = when {
            store.revokingID == session.id -> {
                { ProgressView() }
            }
            session.isCurrent -> {
                { HLRowValue(value = null, status = HLRowStatus(localizedString("sessions.row.current"), tone = HLBadge.Tone.success)) }
            }
            else -> null
        },
    )
}

@Composable
private fun activityCaption(session: SessionEntry): String {
    val `when` = HLDateFormat.relativeTime(session.effectiveActivityDate)
    return localizedString(if (session.hasRecordedActivity) "sessions.row.lastActive %@" else "sessions.row.signedIn %@", `when`)
}

@Composable
private fun SignOutEverywhereSection(store: SessionsStore) = Section {
    if (store.endsConnectionsAndLinks) {
        HLSettingsToggleRow(
            localizedString("sessions.signOutAll.keepShareLinks"), null, store.keepShareLinks, { store.keepShareLinks = it },
            isEnabled = !store.isRevokingOthers, accessibilityID = "sessions.signOutAll.keepShareLinks",
        )
    }
    HLDeleteButton(
        HLDeleteButton.Form.row,
        HLDeleteAction.confirmed(
            localizedString("sessions.signOutAll.confirmTitle"), SignOutEverywhereCopy.confirmBody(store),
            word = localizedString("sessions.signOutAll.confirmAction"), symbol = "rectangle.portrait.and.arrow.right",
        ) { store.revokeOthers() },
        Modifier.testTag("sessions.signOutAllButton"), title = localizedString("sessions.signOutAll.action"), enabled = !store.isRevokingOthers,
    )
    Text(SignOutEverywhereCopy.footer(store), HLTextRole.note)
}

// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: sessions_row_lastactive, sessions_row_signedin: activityCaption
