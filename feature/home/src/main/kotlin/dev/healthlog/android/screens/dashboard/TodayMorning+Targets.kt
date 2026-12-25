package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.util.localized

/** Where a part of the morning read leads. */
sealed interface TodayMorningTarget {
    /** The page of a score. */
    data class Score(val score: TodayScoreTile.Score) : TodayMorningTarget
    data class Route(val route: TodayHeroActionRoute) : TodayMorningTarget
    data object None : TodayMorningTarget
}

/** Last night the page of the sleep score, another card with a ring the readiness, a card without one its link. */
fun TodayMorningPresentation.target(`for`: DailyMorning.Card): TodayMorningTarget = when {
    `for`.kindToken == DailyMorning.Card.Kind.night -> TodayMorningTarget.Score(TodayScoreTile.Score.sleep)
    `for`.ring != null -> TodayMorningTarget.Score(TodayScoreTile.Score.readiness)
    else -> route(href = `for`.href).asTarget()
}

/** The page of a value out of its range. A line without a link opens nothing of its own. */
fun TodayMorningPresentation.target(`for`: DailyMorning.Line): TodayMorningTarget =
    `for`.href?.ifEmpty { null }?.let { route(href = it).asTarget() } ?: TodayMorningTarget.None

private fun TodayHeroActionRoute.asTarget(): TodayMorningTarget = if (this == TodayHeroActionRoute.None) TodayMorningTarget.None else TodayMorningTarget.Route(this)

/** The briefing stands at the top of the overview of the insights. */
fun TodayMorningPresentation.openBriefing(router: AppRouter) = router.requestInsightsOverview()

fun TodayMorningPresentation.open(route: TodayHeroActionRoute, router: AppRouter) = when (route) {
    TodayHeroActionRoute.InsightsOverview -> router.requestInsightsOverview()
    is TodayHeroActionRoute.Insights -> router.openInsights(route.slug)
    else -> Unit
}

/** What a tap does, for the screen reader. */
fun TodayMorningPresentation.accessibilityHint(`for`: TodayMorningTarget): String? = when (`for`) {
    is TodayMorningTarget.Score -> TodayHeroCopy.ringLink(TodayScoreRowPresentation.name(of = `for`.score))
    is TodayMorningTarget.Route -> localized("dashboard.morning.opensInsights")
    TodayMorningTarget.None -> null
}
