package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RecoveryInsightsDTO
import dev.healthlog.android.repositories.availableKinds
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.stores.AppContainer

/** Which pages there are and in which order, read from the stores. */
internal class InsightsOrdering(
    private val container: AppContainer,
    private val pager: InsightsPagerModel,
) {
    val liveOrderedSelections: List<InsightsTabSelection>
        get() = InsightsTabSelection.ordered(container.overview.insightsLayoutStore.layout, availableKinds, availableSpecials, recoveryKinds)

    /** What the wearable reports right now. */
    val liveRecoveryKinds: List<MetricKind>
        get() = container.overview.recoveryInsightsStore.layout.let { it.trends + it.rows }.map { it.kind }

    private val recoveryKinds: List<MetricKind>
        get() {
            if (!container.moduleGate.isEnabled(ModuleKey.recovery)) return emptyList()
            val known = pager.seenRecoveryKinds + liveRecoveryKinds
            return RecoveryInsightsDTO.familyOrder.filter { it in known }
        }

    /** Every kind the account has a reading of. */
    val liveAvailableKinds: Set<MetricKind>
        get() = container.bodyData.measurementsStore.let { store -> InsightsContainerScreen.pageKinds(store.availableKinds + store.recent.map { it.kind } + shownKinds) }

    /** What the start page has a value of. In the first session a tile is tapped before the readings and the counts are here. */
    private val shownKinds: List<MetricKind>
        get() = container.overview.dashboardStore.summary?.metrics.orEmpty().filter { it.latestValue != null }.map { it.kind }

    /** Without the kinds of a module that is switched off. */
    private val availableKinds: Set<MetricKind>
        get() = pager.seenKinds + liveAvailableKinds - moduleDisabledMetricKinds

    val moduleDisabledMetricKinds: Set<MetricKind> get() = container.moduleGate.dashboardDisabledMetricKinds()

    /** Mood, medications and recordings of the heart show once there is one. */
    val liveAvailableSpecials: Set<InsightsSpecialPage>
        get() = buildSet {
            if (container.moodStore.entries.isNotEmpty()) add(InsightsSpecialPage.mood)
            if (container.medicationsStore.medications.isNotEmpty()) add(InsightsSpecialPage.medications)
            // On an account without a workout the page itself says so.
            add(InsightsSpecialPage.workouts)
            if (container.overview.ecgStore.hasRecordings) add(InsightsSpecialPage.ecg)
        }

    private val availableSpecials: Set<InsightsSpecialPage>
        get() = (pager.seenSpecials + liveAvailableSpecials).filterTo(mutableSetOf()) { it.moduleKey?.let(container.moduleGate::isEnabled) != false }
}

// inlined: orderedSelections, pagerPages, pageForSelection: in InsightsContainerScreen
