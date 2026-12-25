package dev.healthlog.android.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HlLogoutConfirmation
import dev.healthlog.android.designsystem.LogoutConfirmation
import dev.healthlog.android.designsystem.LogoutConfirmationState
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.screens.dashboard.TodayAskRoute
import dev.healthlog.android.screens.dashboard.TodayAsksCard
import dev.healthlog.android.screens.dashboard.TodayAsksGroup
import dev.healthlog.android.stores.MfaEnrollmentGateStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.serialization.json.double

/** Says that the account needs a second factor soon. Setting it up is a page of the server. */
@Composable
fun MfaEnrollmentGraceCard(gate: MfaEnrollmentGateStore, baseURL: URL?, defaults: UserDefaults, modifier: Modifier = Modifier) {
    if (baseURL == null) return
    val openURL = LocalUriHandler.current
    var dismissedDueAt by remember { mutableStateOf(defaults.string(forKey = MfaEnrollmentGateStore.graceDismissedDefaultsKey).orEmpty()) }
    val open = { openURL.openUri(baseURL.appendingPathComponent("settings/security").absoluteString) }
    val dueAt = gate.graceDueAt
    if (MfaEnrollmentGateStore.showsRequiredNotice(hasLoaded = gate.hasLoaded, isRequired = gate.isRequired, isEnforcedByServer = gate.isEnforcedByServer)) {
        HomeNoticeCard(MfaEnrollmentGraceCard.required(since = gate.requiredSinceDueAt), modifier, onAction = open)
    } else if (dueAt != null && MfaEnrollmentGateStore.showsGraceNotice(graceDueAt = dueAt, isRequired = gate.isRequired, dismissedDueAt = dismissedDueAt)) {
        HomeNoticeCard(
            MfaEnrollmentGraceCard.grace(until = dueAt), modifier,
            onHide = {
                dismissedDueAt = MfaEnrollmentGateStore.graceDismissalToken(dueAt)
                defaults.set(dismissedDueAt, forKey = MfaEnrollmentGateStore.graceDismissedDefaultsKey)
            },
            onAction = open,
        )
    }
}

object MfaEnrollmentGraceCard {
    fun grace(until: Instant): DailyAsk = notice(
        "second_factor",
        title = localized("mfaEnroll.grace.title"),
        line = localized("mfaEnroll.grace.body %@", HLDateFormat.date(until, style = HLDateFormat.Style.long)),
        actionKey = "daily.action.setUp",
    )

    /** Required already, and the server still serves this session: it stays until it is set up. */
    fun required(since: Instant?): DailyAsk = notice(
        "second_factor",
        title = localized("mfaEnroll.grace.title"),
        line = if (since == null) localized("mfaEnroll.required.bodyNoDate") else localized("mfaEnroll.required.body %@", HLDateFormat.date(since, style = HLDateFormat.Style.long)),
        actionKey = "daily.action.setUp",
        stays = true,
    )
}

/** The session has an end the app cannot move: signing in again starts a new one. "Later" puts it off for the day. */
@Composable
fun SessionEndingNoticeCard(endsAt: Instant?, defaults: UserDefaults, modifier: Modifier = Modifier, logout: suspend () -> Unit) {
    var putOffAt by remember { mutableStateOf(defaults.double(forKey = SessionEndingNoticeCard.putOffDefaultsKey)) }
    val logoutConfirmation = remember { LogoutConfirmationState() }
    if (endsAt == null || SessionEndingNoticeCard.isPutOff(at = putOffAt)) return
    TodayAsksCard(
        listOf(SessionEndingNoticeCard.ask(endsAt)),
        onAction = { _, action ->
            if (TodayAskRoute.resolve(action) is TodayAskRoute.Later) {
                putOffAt = HLClock.now().epochSecond.toDouble()
                defaults.set(putOffAt, forKey = SessionEndingNoticeCard.putOffDefaultsKey)
            } else {
                logoutConfirmation.request()
            }
        },
        modifier = modifier,
        group = TodayAsksGroup.notice,
    )
    HlLogoutConfirmation(logoutConfirmation, reason = LogoutConfirmation.Reason.signInAgain, perform = logout)
}

object SessionEndingNoticeCard {
    const val putOffDefaultsKey = "sessionEndingPutOffAt"

    fun ask(endsAt: Instant): DailyAsk = DailyAsk(
        kind = "session_ending",
        tier = "due",
        itemKey = "session_ending",
        title = localized("session.ending.title %@", HLDateFormat.date(endsAt, style = HLDateFormat.Style.long)),
        body = localized("session.ending.body"),
        actions = listOf(
            DailyPriorityItem.Action(labelKey = "daily.action.signIn", intent = "session.signIn", href = null),
            DailyPriorityItem.Action(labelKey = "daily.action.later", intent = TodayAskRoute.laterPrefix + "session_ending", href = null),
        ),
    )

    /** [at] in seconds since 1970, 0 for never. */
    fun isPutOff(at: Double, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Boolean =
        at > 0 && calendar.isDate(Instant.ofEpochSecond(at.toLong()), inSameDayAs = now)
}
