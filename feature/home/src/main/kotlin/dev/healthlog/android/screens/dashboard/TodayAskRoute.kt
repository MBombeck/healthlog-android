package dev.healthlog.android.screens.dashboard

import androidx.compose.runtime.key
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.SleepRatingSaveFailure
import dev.healthlog.android.models.SleepRatingSaveOutcome
import dev.healthlog.android.repositories.SleepNightRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** What one action of an ask does, decided from its `intent` and, for a link, its `href`. */
sealed interface TodayAskRoute {
    /** The sheet with the doses of the day. */
    data object TakeDose : TodayAskRoute
    data class SnoozeDose(val medicationId: String) : TodayAskRoute
    data class Later(val dismissKey: String) : TodayAskRoute

    /** The answers of an administrator. The server takes them from a browser only, so each leads to its page. */
    data object RelayYes : TodayAskRoute
    data object RelayNo : TodayAskRoute
    data object NoticeLater : TodayAskRoute

    /** A page of the server. */
    data class Web(val path: String) : TodayAskRoute
    data class Navigate(val route: TodayHeroActionRoute) : TodayAskRoute

    /** The emergency card. Android has no Wallet pass of it, so it opens the emergency information of the person. */
    data object EmergencyWallet : TodayAskRoute

    /** The sheet with the five faces. */
    data object RateSleep : TodayAskRoute
    data object StartBloodPressureWeek : TodayAskRoute
    data object None : TodayAskRoute

    /** Whether the row leaves the card with the tap. An action that only opens something answers nothing yet. */
    val takesRowAway: Boolean
        get() = this is SnoozeDose || this is Later

    companion object {
        const val snoozePrefix = "dose.snooze:"
        const val laterPrefix = "ask.later:"
        const val sleepRateIntent = "sleep.rate"
        const val adminPath = "/admin"

        /** @param kind the ask's own. One with a way of its own in the app goes that way whatever its actions name. */
        fun resolve(action: DailyPriorityItem.Action, kind: String? = null): TodayAskRoute {
            val intent = action.intent
            suffix(of = intent, after = snoozePrefix)?.let { return SnoozeDose(it) }
            suffix(of = intent, after = laterPrefix)?.let { return Later(it) }
            if (kind == DailyAsk.Kind.emergencyWallet.rawValue) return EmergencyWallet
            if (kind == DailyAsk.Kind.sleepRating.rawValue || intent == sleepRateIntent) return RateSleep
            return when (intent) {
                "dose.log" -> TakeDose
                "relay.yes" -> RelayYes
                "relay.no" -> RelayNo
                "admin.notice.later" -> NoticeLater
                "admin.setup.open" -> action.href?.takeIf { it.startsWith("/") }?.let { Web(it) } ?: None
                else -> TodayHeroActionRoute.resolve(intent, action.href).let { if (it == TodayHeroActionRoute.None) None else Navigate(it) }
            }
        }

        /** The offer of a week of blood pressure opens its sheet from its first action alone: its "No" can never start one. */
        fun resolve(action: DailyPriorityItem.Action, of: DailyAsk): TodayAskRoute = when {
            of.kindToken != DailyAsk.Kind.bloodPressureWeekOffer -> resolve(action, kind = of.kind)
            action == of.primaryAction -> StartBloodPressureWeek
            else -> resolve(action)
        }

        /** The action that puts an ask aside, the one a pull on its row runs. A consent has none: it is answered, never put off. */
        fun laterAction(of: DailyAsk): DailyPriorityItem.Action? =
            if (of.kindToken == DailyAsk.Kind.bloodPressureWeekOffer) null else of.actions.firstOrNull { resolve(it).takesRowAway }

        /** The ask with the buttons that do something: a dose waits on its row in the list of the day, and one of days ago has none. */
        fun offered(ask: DailyAsk, canSnooze: (String) -> Boolean): DailyAsk =
            ask.copy(actions = ask.actions.filter { action -> (resolve(action) as? SnoozeDose)?.let { canSnooze(it.medicationId) } ?: true })

        /** The night an ask is about: the day its key names, else today in the zone of the account. */
        fun sleepRatingDay(of: DailyAsk, now: Instant = HLClock.now(), timeZone: ZoneId = ProfileDay.timeZone): String =
            suffix(of = of.itemKey, after = DailyAsk.Kind.sleepRating.rawValue + ":")?.takeIf { SleepNightRepository.date(fromDayKey = it) != null }
                ?: ProfileDay.key(now, timeZone = timeZone)

        /** What follows the prefix, its own colons included. */
        private fun suffix(of: String, after: String): String? = of.takeIf { it.startsWith(after) }?.removePrefix(after)?.ifEmpty { null }
    }
}

/** The save behind the sheet with the faces. Once it is through the row goes and the digest is read again; a failure leaves the row and says why. */
object SleepRatingAsk {
    suspend fun rate(
        ask: DailyAsk,
        level: SleepRatingLevel,
        now: Instant = HLClock.now(),
        save: suspend (String, SleepRatingLevel) -> SleepRatingSaveOutcome,
        settled: () -> Unit,
    ): SleepRatingSaveFailure? {
        try {
            save(TodayAskRoute.sleepRatingDay(of = ask, now = now), level)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            return SleepRatingSaveFailure.of(error)
        }
        settled()
        return null
    }
}

/** The rules of the top of the page on a server with the asks. */
object TodayHomeD {
    fun isOn(featureKeys: String?): Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.dailyAsks, stored = featureKeys)

    /** With the asks a due dose asks there, so no second place offers the same. */
    fun showsComplianceCard(homeD: Boolean): Boolean = !homeD

    /** What a person may switch off, in the order of the web. An overdue dose and the questions of the administrator always ask. */
    val optionalAskKinds: List<HeroItemKind> = listOf(
        HeroItemKind.doseWindow, HeroItemKind.preventiveCare, HeroItemKind.upcomingVisit, HeroItemKind.coachCheckin,
        HeroItemKind.syncIssue, HeroItemKind.featureOffer, HeroItemKind.sleepRating,
    )

    /** The switches this server takes. */
    fun offeredAskKinds(featureKeys: String?): List<HeroItemKind> =
        optionalAskKinds.filter { kind -> gate(of = kind)?.let { ServerFeatureKeys.isOpen(it, stored = featureKeys) } ?: true }

    /** What a save may send: a category of a later server never goes to an older one, which refuses it. */
    fun sendable(kinds: List<HeroItemKind>, featureKeys: String?, stored: List<String>?): List<HeroItemKind> = kinds.filter { kind ->
        gate(of = kind)?.let { ServerFeatureKeys.isOpen(it, stored = featureKeys) || kind.rawValue in stored.orEmpty() } ?: true
    }

    private fun gate(of: HeroItemKind): ServerFeatureKey? = when (of) {
        HeroItemKind.featureOffer -> ServerFeatureKey.dailyAskEmergencyWallet
        HeroItemKind.sleepRating -> ServerFeatureKey.sleepNightRating
        else -> null
    }
}
