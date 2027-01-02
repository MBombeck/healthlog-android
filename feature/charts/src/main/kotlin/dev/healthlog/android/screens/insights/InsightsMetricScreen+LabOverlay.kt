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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.MenuPickerGroup
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.TimelineLabMarker
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.TimelineRepository
import dev.healthlog.android.screens.charts.BloodPressureTimeOfDaySection
import dev.healthlog.android.screens.charts.ChartCoachReadLine
import dev.healthlog.android.screens.charts.ChartLabOverlay
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekModel
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekOption
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.ChartLabOverlayModel
import dev.healthlog.android.stores.ChartLabOverlayPreference
import dev.healthlog.android.stores.activePartOfDay
import dev.healthlog.android.stores.choosePartOfDay
import dev.healthlog.android.stores.loadPartOfDay
import dev.healthlog.android.stores.partOfDayApplies
import dev.healthlog.android.stores.partOfDayWindow
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.observed
import java.time.Instant
import kotlin.math.min

object InsightsChartExtras {
    /** The blood pressure page of a server that can narrow the chart. */
    fun partOfDayAvailable(kind: MetricKind, serverVersion: String?): Boolean =
        kind == MetricKind.bloodPressure && serverVersion != null &&
            ServerVersionInfo(serverVersion).isAtLeast(BloodPressureTimeOfDayRepository.minimumServerVersion)

    /** A server with the lab values in the timeline, and the module switched on. It is opt-in, so an answer that does not name it is off too. */
    fun labOverlayAvailable(serverVersion: String?, timelineModule: Boolean?): Boolean =
        timelineModule == true && serverVersion != null && ServerVersionInfo(serverVersion).isAtLeast(TimelineRepository.minimumServerVersion)
}

/**
 * What is rare, behind "Advanced" under the chart: the blood pressure of the
 * mornings, middays or evenings, the guided week, and one lab value over the
 * same days. A chosen lab value stands under the chart whether it is open or not.
 */
@Composable
fun InsightsChartExtras(
    kind: MetricKind,
    store: ChartDetailStore,
    /** The guided week, when this record may start or end one. */
    week: BloodPressureWeekModel? = null,
    weekService: BloodPressureWeekServing? = null,
    container: AppContainer? = null,
    /** The page of the report a lab value was read from. */
    openRecord: (RelatedLink) -> (() -> Unit)? = { null },
) {
    // From a week up only: one day has no daily means to narrow.
    val partAvailable = InsightsChartExtras.partOfDayAvailable(kind, KnownServerVersion.observed.value) &&
        ChartDetailStore.partOfDayApplies(kind, store.range) && !store.partOfDayChart.isUnsupported
    val weekShown = week != null && weekService != null
    val labModel = remember(kind, container) {
        container?.let { ChartLabOverlayModel(kind, it.overview.timelineRepo, ChartLabOverlayPreference(it.defaults)) }
    }
    val lab = labModel?.takeIf {
        InsightsChartExtras.labOverlayAvailable(KnownServerVersion.observed.value, container?.moduleGate?.modules?.get(ModuleKey.timeline.wireKey)) && !it.isRefused
    }
    if (!partAvailable && !weekShown && lab == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(store.activePartOfDay, store.range) { if (partAvailable) store.loadPartOfDay() }
    var labAttempt by remember { mutableIntStateOf(0) }
    if (lab != null) LaunchedEffect(lab, store.range, lab.selectedKey, labAttempt) { lab.load(days = store.range.rawValue) }
    Column {
        if (lab != null) labOverlay(lab, store.range.rawValue, openRecord) { labAttempt += 1 }
        HLLinkButton(localizedString("Advanced"), Modifier.testTag("insights.metric.advanced"), isExpanded = expanded) { expanded = !expanded }
        AnimatedVisibility(
            expanded,
            enter = fadeIn(hlAnimation(tween(250, easing = EaseInOut))) + expandVertically(hlAnimation(tween(250, easing = EaseInOut))),
            exit = fadeOut(hlAnimation(tween(250, easing = EaseInOut))) + shrinkVertically(hlAnimation(tween(250, easing = EaseInOut))),
        ) {
            HLCard(modifier = Modifier.padding(top = HLSpace.sm)) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    if (partAvailable) optionRow(localizedString("chart.partOfDay.title")) { partPicker(store) }
                    if (week != null && weekService != null) {
                        optionRow(localizedString("bpWeek.title")) { BloodPressureWeekOption(week, weekService) }
                        if (week.endFailed) HLFormErrorText(localizedString("Save failed. Please try again."))
                    }
                    if (lab != null) {
                        LaunchedEffect(lab) { lab.loadChoices() }
                        optionRow(localizedString("insights.labOverlay.choose")) { labChoice(lab) }
                    }
                }
            }
        }
    }
}

/** The chosen lab value under the chart. One the record does not have says nothing. */
@Composable
private fun labOverlay(model: ChartLabOverlayModel, days: Int, openRecord: (RelatedLink) -> (() -> Unit)?, retry: () -> Unit) {
    val phase = model.phase
    if (phase == ChartLabOverlayModel.Phase.Idle || phase == ChartLabOverlayModel.Phase.Missing) return
    Box(Modifier.padding(bottom = HLSpace.sm)) {
        when (phase) {
            is ChartLabOverlayModel.Phase.Loaded -> ChartLabOverlay(phase.series, chartWindow(days), model.isRefreshing, openRecord)
            ChartLabOverlayModel.Phase.Failed -> HLCard {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                    Text(localizedString("insights.labOverlay.error"), HLTextRole.factLabel)
                    HLButton(HLControlWord.retry.text, Modifier.testTag("insights.labOverlay.retry"), variant = HLButton.Variant.secondary, action = retry)
                }
            }
            else -> HLCard(modifier = Modifier.testTag("insights.labOverlay.loading")) {
                Box(Modifier.fillMaxWidth().heightIn(min = ChartLabOverlay.chartHeight), Alignment.Center) { ProgressView() }
            }
        }
    }
}

/** From the start of the first day to the end of today. */
private fun chartWindow(days: Int): ClosedRange<Instant> {
    val calendar = Calendar.current
    val (from, to) = ChartDetailStore.partOfDayWindow(days = days, now = HLClock.now(), calendar = calendar)
    return from..calendar.startOfDay(calendar.dateByAddingDays(1, to = to))
}

@Composable
private fun labChoice(model: ChartLabOverlayModel) {
    val loading = localizedString("Loading")
    when (val choices = model.choices) {
        ChartLabOverlayModel.Choices.NotLoaded, ChartLabOverlayModel.Choices.Loading -> ProgressView(Modifier.semantics { contentDescription = loading })
        ChartLabOverlayModel.Choices.Failed -> HLLinkButton(
            HLControlWord.retry.text, Modifier.width(IntrinsicSize.Max).testTag("insights.labOverlay.choice.retry"), "arrow.clockwise", HLLinkButton.Alignment.leading,
        ) {
            model.retryChoices()
            Task { model.loadChoices() }
        }
        is ChartLabOverlayModel.Choices.Loaded ->
            if (choices.markers.isEmpty()) Text(localizedString("insights.labOverlay.noMarkers"), HLTextRole.factLabel) else labPicker(model, choices.markers)
    }
}

@Composable
private fun labPicker(model: ChartLabOverlayModel, markers: List<TimelineLabMarker>) {
    val none = localizedString("insights.labOverlay.none")
    val other = localizedString("insights.labOverlay.otherPanel")
    // One that is chosen and no longer in the record reads as none.
    MenuPicker(
        title = localizedString("insights.labOverlay.choose"),
        groups = listOf(MenuPickerGroup(null, listOf<String?>(null))) + ChartLabOverlayModel.groups(markers).map { group -> MenuPickerGroup(group.panel ?: other, group.markers.map { it.key }) },
        selection = model.selectedKey?.takeIf { key -> markers.any { it.key == key } },
        onSelect = model::select,
        label = { key -> markers.firstOrNull { it.key == key }?.name ?: none },
        modifier = Modifier.testTag("insights.labOverlay.choice"),
        foregroundStyle = HLText.secondary,
    )
}

@Composable
private fun optionRow(title: String, trailing: @Composable () -> Unit) {
    // A link takes all the width it is given, and the title beside it would have none.
    val control = @Composable { Box(Modifier.width(IntrinsicSize.Max)) { trailing() } }
    Box(Modifier.heightIn(min = 44.dp), Alignment.CenterStart) {
        ViewThatFits(
            forms = listOf<@Composable () -> Unit>(
                {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm * 3), Alignment.CenterVertically) {
                        Text(title, HLTextRole.prose, Modifier.weight(1f))
                        control()
                    }
                },
                {
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs)) {
                        Text(title, HLTextRole.prose)
                        control()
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
// omitted: options, PartLoadKey, LabLoadKey: parts of the view above
// inlined: resolvedLabModel, labAvailable: the view above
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
