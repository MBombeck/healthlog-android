package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.stores.IntegrationRoute
import kotlinx.coroutines.flow.takeWhile

/**
 * Where a hint of the server leads, decided from its `intent` and, where the
 * intent says so, its `href`. An intent this app does not know goes to the page
 * its link names among the insights, else nowhere; never to a path of the web.
 */
sealed interface TodayHeroActionRoute {
    data class CoachKeep(val planId: String) : TodayHeroActionRoute
    data class CoachLetGo(val planId: String) : TodayHeroActionRoute
    data object Coach : TodayHeroActionRoute

    /** The sheet with the doses of the day. */
    data object Intakes : TodayHeroActionRoute
    data object Integrations : TodayHeroActionRoute

    /** The page of the health data of the phone. The server says "apple-health" for it on every platform. */
    data object AppleHealthSettings : TodayHeroActionRoute
    data class Integration(val route: IntegrationRoute) : TodayHeroActionRoute

    /** Straight to doing the check-up that is due, else the list. */
    data object CheckupFrontDoor : TodayHeroActionRoute
    data object CheckupsList : TodayHeroActionRoute
    data class Visit(val id: String) : TodayHeroActionRoute
    data object InsightsOverview : TodayHeroActionRoute
    data class Insights(val slug: String) : TodayHeroActionRoute
    data object None : TodayHeroActionRoute

    companion object {
        const val coachKeepPrefix = "coach.checkin.keep:"
        const val coachLetGoPrefix = "coach.checkin.letGo:"
        private const val appleHealthSource = "apple-health"

        fun resolve(intent: String, href: String?): TodayHeroActionRoute {
            planId(from = intent, prefix = coachKeepPrefix)?.let { return CoachKeep(it) }
            planId(from = intent, prefix = coachLetGoPrefix)?.let { return CoachLetGo(it) }
            return when (intent) {
                "coach.checkin.adjust" -> Coach
                "dose.log" -> Intakes
                "sync.reconnect", "sync.open" -> syncOpen(href)
                "checkup.view" -> visitId(href)?.let { Visit(it) } ?: CheckupFrontDoor
                "visit.view" -> visitId(href)?.let { Visit(it) } ?: CheckupsList
                "ecg.view" -> InsightsOverview
                "milestone.view", "pulse.view" -> insightsSlug(from = href)?.let { Insights(it) } ?: InsightsOverview
                else -> insightsSlug(from = href)?.let { Insights(it) } ?: None
            }
        }

        /** The source stands behind the `#`; without one the list. */
        fun syncOpen(href: String?): TodayHeroActionRoute {
            if (href == null || '#' !in href) return Integrations
            val source = href.substringAfter('#')
            if (source == appleHealthSource) return AppleHealthSettings
            return IntegrationRoute.of(source)?.let { Integration(it) } ?: Integrations
        }

        fun planId(from: String, prefix: String): String? = from.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.ifEmpty { null }

        /** The slug of `/insights/<slug>` or `/insights#<slug>`; null means the overview. */
        fun insightsSlug(from: String?): String? {
            if (from == null || "/insights" !in from) return null
            if ("/insights/" in from) return from.substringAfter("/insights/").takeWhile { it != '?' && it != '#' && it != '/' }.ifEmpty { null }
            return from.substringAfter('#', "").ifEmpty { null }
        }

        /** From `DeepLinkRoute.fromPushPath`: the visit of `/checkups?visit=<id>`. */
        private fun visitId(href: String?): String? {
            if (href == null || href.substringBefore('?') != "/checkups") return null
            return href.substringAfter('?', "").substringBefore('#').split('&').firstOrNull { it.startsWith("visit=") }?.substringAfter('=')?.ifEmpty { null }
        }
    }
}
