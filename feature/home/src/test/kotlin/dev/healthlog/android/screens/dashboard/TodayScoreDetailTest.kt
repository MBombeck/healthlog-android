package dev.healthlog.android.screens.dashboard

import android.os.Looper
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.stores.AppRouter
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Where the scores of the start page lead. */
class TodayScoreDetailTest : RuleTest() {
    private val world = HomeWorld()
    private val opened = mutableListOf<InsightsScoreCardDetail>()

    private fun open(score: TodayScoreTile.Score) = TodayScoreDetail.open(score, world.container, DashboardDoors(openScore = { opened += it }))

    @Test
    fun `the health score opens its page at once`() {
        open(TodayScoreTile.Score.health)
        assertEquals(listOf(InsightsScoreCardDetail.HealthScore), opened)
        assertEquals(AppRouter.TabIdentifier.home, world.container.appRouter.selectedTab)
    }

    @Test
    fun `a score the server has none of leads to the overview`() {
        open(TodayScoreTile.Score.sleep)
        val until = System.nanoTime() + 5_000_000_000
        while (world.container.appRouter.selectedTab == AppRouter.TabIdentifier.home && System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(AppRouter.TabIdentifier.insights, world.container.appRouter.selectedTab)
        assertEquals(emptyList<InsightsScoreCardDetail>(), opened)
    }
}
