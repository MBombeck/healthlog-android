package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.DerivedInsightsStore
import dev.healthlog.android.util.Task

/** Where a score on the start page leads: its own page. */
object TodayScoreDetail {
    /** The page of a score, from the scores already read or by a read of its own. Null when the server has none to show. */
    suspend fun detail(`for`: TodayScoreTile.Score, `in`: DerivedInsightsStore): InsightsScoreCardDetail? {
        val metric = `for`.derivedMetric ?: return InsightsScoreCardDetail.HealthScore.takeIf { `for` == TodayScoreTile.Score.health }
        val known = `in`.metrics.firstOrNull { it.metric == metric } ?: `in`.fetchSingle(metric = metric)
        return known?.let { InsightsScoreCardDetail.Derived(it) }
    }

    /** Opens it. Without a page the overview of the insights, where the tile of the score stands. */
    fun open(score: TodayScoreTile.Score, container: AppContainer, doors: DashboardDoors) = when (score) {
        TodayScoreTile.Score.health -> doors.openScore(InsightsScoreCardDetail.HealthScore)
        TodayScoreTile.Score.medications -> container.appRouter.selectedTab = AppRouter.TabIdentifier.meds
        TodayScoreTile.Score.cycle -> doors.openCycle()
        TodayScoreTile.Score.sleep, TodayScoreTile.Score.readiness, TodayScoreTile.Score.recovery -> {
            Task {
                val detail = detail(`for` = score, `in` = container.overview.derivedInsightsStore)
                if (detail != null) doors.openScore(detail) else container.appRouter.requestInsightsOverview()
            }
            Unit
        }
    }
}
