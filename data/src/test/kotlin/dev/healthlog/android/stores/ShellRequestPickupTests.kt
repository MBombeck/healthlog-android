package dev.healthlog.android.stores

import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.MetricKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `ShellRequestPickupTests`, and what of `ModuleOffSurfacesTests` is about the ways through the app. */
class ShellRequestPickupTests {
    private val router = AppRouter()

    @Test
    fun `a request made while the shell is off the screen comes out once`() {
        router.requestMoodQuickEntry()
        assertEquals(listOf(ShellQuickRequest.Mood), router.consumeShellRequests())
        assertEquals(emptyList<ShellQuickRequest>(), router.consumeShellRequests())
        router.requestMedicationQuickIntake()
        router.requestMeasure(prefill = MetricKind.weight)
        assertEquals(listOf(ShellQuickRequest.MedicationQuickIntake, ShellQuickRequest.MeasurePrefill(MetricKind.weight)), router.consumeShellRequests())
        assertEquals(emptyList<ShellQuickRequest>(), router.consumeShellRequests())
    }

    @Test
    fun `the coach and a symptom are asked for once each`() {
        router.requestSymptomQuickEntry()
        router.requestCoach()
        assertTrue(router.consumeSymptomQuickEntryRequest())
        assertFalse(router.consumeSymptomQuickEntryRequest())
        assertTrue(router.consumeAskCoachRequest())
        assertFalse(router.consumeAskCoachRequest())
        assertEquals(AppRouter.TabIdentifier.insights, router.selectedTab)
    }

    @Test
    fun `a metric opens its page in the insights, one without a page its values`() {
        router.selectInsightsMetric(MetricKind.hrvRMSSD)
        assertEquals(AppRouter.TabIdentifier.insights, router.selectedTab)
        val slug = router.consumePendingInsightsMetric()
        router.selectInsightsMetric(MetricKind.hrv)
        assertEquals("both variabilities share one place", slug, router.consumePendingInsightsMetric())
        assertNull("once", router.consumePendingInsightsMetric())
        router.selectInsightsMetric(MetricKind.mood)
        assertEquals("mood", router.consumePendingInsightsMetric())
        val without = MetricKind.selectableCases.first { dev.healthlog.android.screens.insights.InsightsTabSlug.slug(forKind = it) == null }
        router.selectInsightsMetric(without)
        assertEquals(AppRouter.TabIdentifier.more, router.selectedTab)
        assertEquals(listOf<Any>(MeasurementListRoute(without)), router.morePath.toList())
    }

    @Test
    fun `the timeline opens once however often the row is tapped`() {
        router.openTimelineFromInsights()
        router.openTimelineFromInsights()
        assertEquals(listOf<Any>(InsightsRoute.timeline), router.insightsPath.toList())
        router.requestInsightsOverview()
        assertTrue(router.insightsPath.isEmpty())
    }

    @Test
    fun `a way into an area that is off ends on the first page and says so`() {
        router.isModuleEnabled = { it != ModuleKey.mood && it != ModuleKey.medications }
        router.requestMoodQuickEntry()
        assertEquals(emptyList<ShellQuickRequest>(), router.consumeShellRequests())
        val first = checkNotNull(router.moduleOffNotice)
        assertEquals("module.off.notice.mood.title", first.titleKey)
        router.requestMedicationQuickIntake()
        val second = checkNotNull(router.moduleOffNotice)
        assertEquals("module.off.notice.medications.title", second.titleKey)
        router.dismissModuleOffNotice(first)
        assertEquals("a second way is a second notice", second, router.moduleOffNotice)
        router.openModuleSettings()
        assertNull(router.moduleOffNotice)
        assertEquals(listOf<Any>(SettingsRoute.root, SettingsRoute.modules), router.morePath.toList())
    }

    @Test
    fun `nobody who signs in next finds a request of the one before`() {
        router.isModuleEnabled = { false }
        router.requestMoodQuickEntry()
        router.selectInsightsMetric(MetricKind.weight)
        router.resetNavigationForSignOut()
        assertNull(router.moduleOffNotice)
        assertNull(router.consumePendingInsightsMetric())
    }
}
