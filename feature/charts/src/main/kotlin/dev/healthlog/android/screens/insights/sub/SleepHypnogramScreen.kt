package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChartLegend
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRangeBandMetrics
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.SleepNightDTO
import dev.healthlog.android.models.SleepNightOverlayKind
import dev.healthlog.android.models.SleepNightOverlaySelection
import dev.healthlog.android.models.SleepNightOverlays
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.SleepRatingSaveOutcome
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.models.records.over
import dev.healthlog.android.screens.insights.SleepDurationFormat
import dev.healthlog.android.screens.insights.SleepNightDay
import dev.healthlog.android.screens.measure.save
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.observed

/** One night: its times, its stages over time, how it felt, and the naps of the day. */
@Composable
fun SleepHypnogramScreen(
    /** The night to open; null is the latest one. */
    dayKey: String?,
    services: SleepHypnogramServices,
    units: UnitPreferences,
    onBack: () -> Unit,
    initialNight: SleepNightDTO? = null,
) {
    var chosen by rememberSaveable { mutableStateOf(dayKey) }
    val loader = remember { SleepHypnogramLoader(initialNight) }
    val rating = remember { SleepNightRatingModel() }
    var overlayChoice by remember { mutableStateOf(services.defaults.string(forKey = SleepNightOverlaySelection.defaultsKey)) }
    LaunchedEffect(chosen) { loader.load(chosen, services.source) }

    val title = localizedString("sleep.hypnogram.title")
    val night = loader.night
    val displayed = chosen ?: loader.latestDayKey
    HLNavigationPage(onBack, pushedHead = title) {
        HLPage {
            HLTabHeader(
                title, titleIdentifier = "insights.page.header.title.hypnogram",
                actions = HLTabHeaderActions(HLTabHeaderAction.info(InsightsSpecialPageInfo.sleepStages(), identifier = "sleep.hypnogram.info")),
            )
            if (displayed != null) SleepNightNavigationHeader(displayed, loader.latestDayKey, loader.isLoading) { chosen = it }
            when (val content = SleepHypnogramScreen.content(night, loader.isLoading)) {
                SleepHypnogramScreen.Content.Loading -> loadingState()
                is SleepHypnogramScreen.Content.Night -> {
                    val session = content.session
                    HLCard {
                        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                            summary(session, showsDay = displayed == null)
                            if (SleepNightRatingGate.isShown(ServerFeatureKeys.observed.value, services.activeRecord())) {
                                SleepNightRatingRow(
                                    dayKey = SleepNightDay.dayKey(session),
                                    stored = night?.rating,
                                    model = rating,
                                    save = services.rate,
                                    onSaved = { key, level -> loader.applyRating(level, key) },
                                )
                            }
                        }
                    }
                    val overlays = SleepHypnogramScreen.drawableOverlays(night, session)
                    val shown = SleepNightOverlaySelection.shown(chosen = SleepNightOverlaySelection.decode(overlayChoice), overlays = night?.overlays)
                    HLSectionHeader(localizedString("sleep.hypnogram.section"), rank = HLSectionRank.area)
                    HLCard {
                        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                            hypnogramBody(session, overlays, shown)
                            if (overlays != null) {
                                SleepNightOverlayControls(overlays, shown, units) { kind ->
                                    val next = SleepNightOverlaySelection.encode(
                                        SleepNightOverlaySelection.toggled(kind, chosen = SleepNightOverlaySelection.decode(overlayChoice), shown = shown),
                                    )
                                    overlayChoice = next
                                    services.defaults.set(next, forKey = SleepNightOverlaySelection.defaultsKey)
                                }
                            }
                        }
                    }
                    legend(session)
                    napsSection(night?.naps.orEmpty())
                }
                SleepHypnogramScreen.Content.NapsOnly -> napsSection(night?.naps.orEmpty())
                SleepHypnogramScreen.Content.Empty ->
                    if (loader.loadError) {
                        HLErrorState({ loader.load(chosen, services.source) }, message = localizedString("sleep.hypnogram.error"))
                    } else {
                        HLEmptyState("moon.zzz", localizedString("sleep.hypnogram.empty"), Modifier.testTag("sleep.hypnogram.empty"))
                    }
            }
        }
    }
}

/** What the page of a night asks for. iOS takes it from the environment. */
class SleepHypnogramServices(
    val source: SleepNightSource,
    val rate: suspend (String, SleepRatingLevel) -> SleepRatingSaveOutcome,
    /** The record of somebody else the page reads, null for the own one. */
    val activeRecord: () -> AccountAccessEntry? = { null },
    val defaults: UserDefaults = UserDefaults.standard,
)

@Composable
private fun summary(session: SleepSession, showsDay: Boolean) {
    if (showsDay) SleepNightDay.label(SleepNightDay.dayKey(session))?.let { Text(it, HLTextRole.rowSubtitle) }
    HLStatGrid(
        listOf(
            HLStatCell(localizedString("sleep.summary.inBed"), SleepDurationFormat.hoursMinutes(session.inBedMinutes)),
            HLStatCell(localizedString("sleep.summary.bedtime"), SleepHypnogramScreen.clock(session.start, SleepHypnogramScreen.displayZone(session))),
            HLStatCell(localizedString("sleep.summary.awake"), SleepDurationFormat.hoursMinutes(session.awakeMinutes)),
            HLStatCell(localizedString("sleep.summary.awakenings"), session.awakenings?.toString() ?: HLValueFormat.placeholder),
        ),
        minimumCellWidth = HLLayout.statCellWideMinWidth,
    )
    SleepSourceDiscrepancyNote(session)
    SleepHypnogramScreen.zoneNote(session)?.let { Text(it, HLTextRole.note, Modifier.testTag("sleep.hypnogram.zone")) }
}

@Composable
private fun hypnogramBody(session: SleepSession, overlays: SleepNightOverlays?, shown: List<SleepNightOverlayKind>) {
    val chart = SleepHypnogramScreen.chartSession(session)
    when {
        chart != null -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            SleepHypnogramChart(chart, overlays?.let { SleepHypnogramScreen.overlayLines(it, shown, over = chart) }.orEmpty(), SleepHypnogramScreen.chartAccessibilityLabel(session))
            // The label of the chart says it too.
            SleepHypnogramScreen.timelineSourceCaption(session)?.let {
                Text(it, HLTextRole.rowSubtitle, Modifier.testTag("sleep.hypnogram.timelineSource").clearAndSetSemantics {})
            }
        }
        session.segments.isEmpty() -> HLEmptyNote(localizedString("sleep.hypnogram.noSegments"))
        else -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            // The rows of the legend say the times.
            Row(
                Modifier.fillMaxWidth().height(SleepHypnogramScreen.distributionStripHeight).clip(RoundedCornerShape(HLRangeBandMetrics.cornerRadius)).clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                for (item in SleepHypnogramLayout.distribution(session)) Box(Modifier.weight(item.fraction).fillMaxHeight().background(SleepHypnogramScreen.color(item.stage)))
            }
            Text(localizedString("sleep.hypnogram.summaryOnly"), HLTextRole.rowSubtitle)
        }
    }
}

@Composable
private fun legend(session: SleepSession) {
    val stages = SleepHypnogramScreen.orderedStages(SleepHypnogramScreen.legendSegments(session)).asReversed()
    if (stages.isEmpty()) return
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLChartLegend(
                stages.map { stage ->
                    HLChartLegend.Item(
                        HLChartLegend.Mark.Area(SleepHypnogramScreen.color(stage)), localizedString(stage.displayKey),
                        value = session.stages[stage]?.let { SleepDurationFormat.hoursMinutes(it) },
                    )
                },
                arrangement = HLChartLegend.Arrangement.Rows,
            )
            HLSourcesLink(MedicalSourceTopic.SleepRhythm)
        }
    }
}

@Composable
private fun napsSection(naps: List<SleepSession>) {
    if (naps.isEmpty()) return
    HLSectionHeader(localizedString("sleep.naps.section"), rank = HLSectionRank.area)
    HLCard(layout = HLCardLayout.rows) {
        for (nap in naps) {
            val zone = SleepHypnogramScreen.displayZone(nap)
            HLRow(
                HLNumberFormat.range(SleepHypnogramScreen.clock(nap.start, zone), SleepHypnogramScreen.clock(nap.end, zone)),
                value = SleepDurationFormat.hoursMinutes(nap.asleepMinutes ?: nap.inBedMinutes),
            )
        }
    }
}

@Composable
private fun loadingState() = HLCard {
    Row(
        Modifier.fillMaxWidth().padding(vertical = HLLayout.cardInset),
        Arrangement.spacedBy(HLSpace.sm, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        ProgressView()
        Text(localizedString("sleep.hypnogram.loading"), HLTextRole.note)
    }
}
// inlined: hypnogramCard, summaryRow, ratingRow, activeAccount, nightNavigationHeader, displayedDayKey, emptyState, load: SleepHypnogramScreen above
// inlined: durationText, countText, bedtimeText, napTimeRange, stageRows, summaryDistribution, hypnogramChart: the parts above and SleepHypnogramChart
// inlined: hlPushedPageHead: HLNavigationPage
// inlined: role rowSubtitle 3 of 4: the labels of the lanes belong to the axis
// omitted: t_start_e4bb, t_end_f4db: names of the marks in Swift Charts, which nobody reads
