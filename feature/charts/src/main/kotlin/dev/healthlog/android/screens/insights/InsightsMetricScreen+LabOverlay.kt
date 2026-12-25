package dev.healthlog.android.screens.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.screens.charts.BloodPressureTimeOfDaySection
import dev.healthlog.android.screens.charts.ChartCoachReadLine
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekModel
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekOption
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.activePartOfDay
import dev.healthlog.android.stores.choosePartOfDay
import dev.healthlog.android.stores.loadPartOfDay
import dev.healthlog.android.stores.partOfDayApplies
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.observed
import kotlin.math.min

object InsightsChartExtras {
    /** The blood pressure page of a server that can narrow the chart. */
    fun partOfDayAvailable(kind: MetricKind, serverVersion: String?): Boolean =
        kind == MetricKind.bloodPressure && serverVersion != null &&
            ServerVersionInfo(serverVersion).isAtLeast(BloodPressureTimeOfDayRepository.minimumServerVersion)

    // omitted: labOverlayAvailable, labAvailable, labModel, labOverlay, chartWindow, labChoice, labPicker, resolvedLabModel, LabLoadKey: the lab marker under a chart needs the timeline module, which is off until someone switches it on in the settings
}

/** What is rare, behind "Advanced" under the chart: the blood pressure of the mornings, middays or evenings. */
@Composable
fun InsightsChartExtras(
    kind: MetricKind,
    store: ChartDetailStore,
    /** The guided week, when this record may start or end one. */
    week: BloodPressureWeekModel? = null,
    weekService: BloodPressureWeekServing? = null,
) {
    // From a week up only: one day has no daily means to narrow.
    val partAvailable = InsightsChartExtras.partOfDayAvailable(kind, KnownServerVersion.observed.value) &&
        ChartDetailStore.partOfDayApplies(kind, store.range) && !store.partOfDayChart.isUnsupported
    val weekShown = week != null && weekService != null
    if (!partAvailable && !weekShown) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(store.activePartOfDay, store.range) { if (partAvailable) store.loadPartOfDay() }
    Column {
        HLLinkButton(localizedString("Advanced"), Modifier.testTag("insights.metric.advanced"), isExpanded = expanded) { expanded = !expanded }
        AnimatedVisibility(
            expanded,
            enter = fadeIn(hlAnimation(tween(250, easing = EaseInOut))) + expandVertically(hlAnimation(tween(250, easing = EaseInOut))),
            exit = fadeOut(hlAnimation(tween(250, easing = EaseInOut))) + shrinkVertically(hlAnimation(tween(250, easing = EaseInOut))),
        ) {
            HLCard(modifier = Modifier.padding(top = HLSpace.sm)) {
                Column {
                    if (partAvailable) optionRow(localizedString("chart.partOfDay.title")) { partPicker(store) }
                    if (partAvailable && weekShown) Divider()
                    if (week != null && weekService != null) {
                        optionRow(localizedString("bpWeek.title")) { BloodPressureWeekOption(week, weekService) }
                        if (week.endFailed) HLFormErrorText(localizedString("Save failed. Please try again."))
                    }
                }
            }
        }
    }
}

@Composable
private fun optionRow(title: String, trailing: @Composable () -> Unit) {
    Box(Modifier.heightIn(min = 44.dp), Alignment.CenterStart) {
        ViewThatFits(
            forms = listOf<@Composable () -> Unit>(
                {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm * 3), Alignment.CenterVertically) {
                        Text(title, HLTextRole.prose, Modifier.weight(1f))
                        trailing()
                    }
                },
                {
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
                        Text(title, HLTextRole.prose)
                        trailing()
                    }
                },
            ),
        )
    }
}

@Composable
private fun partPicker(store: ChartDetailStore) {
    val wholeDay = localizedString("chart.partOfDay.wholeDay")
    MenuPicker(
        title = localizedString("chart.partOfDay.title"),
        options = listOf(null) + BloodPressureTimeOfDay.Part.entries,
        selection = store.activePartOfDay,
        onSelect = { store.choosePartOfDay(it) },
        label = { part -> if (part == null) wholeDay else BloodPressureTimeOfDaySection.name(part) },
        foregroundStyle = HLText.secondary,
    )
}
// omitted: options, PartLoadKey: parts of the view above
// inlined: advancedLink: parts of the view above

// MARK: - The usual range over the chart

/** The first sentence of the chart card. */
internal val InsightsMetricScreenState.coachReadHeadline: String?
    get() = ChartCoachReadLine.text(coachRead, kind, services.settingsStore.unitPreferences)

/** Once per page. A failure leaves the card without the sentence. Returns whether the read arrived. */
internal suspend fun InsightsMetricScreenState.loadCoachRead(): Boolean {
    val metric = CoachReadRepository.metric(kind) ?: return true
    return try {
        coachRead = services.coachReadRepo.fetch(metric)
        true
    } catch (failure: HLError) {
        coachRead = null
        LoadFreshness.arrived(despite = failure)
    }
}
// inlined: HLHitTarget.minimum 0 of 1: the row of the menu is that high
