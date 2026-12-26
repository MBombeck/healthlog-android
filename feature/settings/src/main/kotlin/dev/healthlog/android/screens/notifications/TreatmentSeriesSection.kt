package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLObjectCard
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.TreatmentSeriesStatus
import dev.healthlog.android.models.displayName
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.TreatmentSeriesListModel
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.Task

/** The series of treatments under the check-ups. A server without them shows none of it. */
@Composable
fun TreatmentSeriesSection(model: TreatmentSeriesListModel, pulls: Int, container: AppContainer) {
    val path = LocalNavigationPath.current
    var isCreating by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    HlFreshTask(id = pulls to revision) { model.load() }
    (model.phase as? TreatmentSeriesListModel.Phase.Loaded)?.let { loaded ->
        Column(Modifier.testTag("series.section"), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("series.heading"), rank = HLSectionRank.area) {
                HLLinkButton(localizedString("series.add"), Modifier.testTag("series.add"), "plus") { isCreating = true }
            }
            for (series in loaded.series) {
                key(series.id) {
                    HlRowLink(
                        { path?.add(PushedPage { TreatmentSeriesDetailScreen(series.id, container, onChanged = { Task { model.load() } }, onBack = { path.pop() }) }) },
                        Modifier.testTag("series.card.${series.id}"),
                    ) { TreatmentSeriesCard(series) }
                }
            }
        }
    }
    Sheet(isCreating, {
        isCreating = false
        revision += 1
    }) { TreatmentSeriesSheet(container.bodyData.treatmentSeriesRepo, editing = null, episodes = { container.illnessRepo.episodes() }) {} }
}

@Composable
fun TreatmentSeriesCard(series: TreatmentSeriesDTO) =
    HLObjectCard(TreatmentSeriesWording.title(series.title), trailing = { TreatmentSeriesStatusBadge(series.status) }) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            TreatmentSeriesProgress(series)
            series.performer?.displayName?.let { Text(it, HLTextRole.rowTitle, lineLimit = 2) }
            TreatmentSeriesWording.meta(series)?.let { Text(it, HLTextRole.rowSubtitle) }
        }
    }

@Composable
fun TreatmentSeriesStatusBadge(status: TreatmentSeriesStatus) {
    TreatmentSeriesWording.status(status)?.let { HLBadge(it, tone = TreatmentSeriesWording.tone(status)) }
}

/** How far it is, in words, and as a bar when it has an end. */
@Composable
fun TreatmentSeriesProgress(series: TreatmentSeriesDTO, modifier: Modifier = Modifier) {
    val done = series.sessions?.done ?: 0
    val text = TreatmentSeriesWording.progress(done, series.plannedSessions)
    Row(modifier, Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
        Text(text, HLTextRole.rowValue)
        TreatmentSeriesWording.progressFraction(done, series.plannedSessions)?.let {
            ProgressView(it, Modifier.weight(1f).semantics { contentDescription = text }, tint = HLChartTints.series)
        }
    }
}

// inlined: TreatmentSeriesRoute: PushedPage
// inlined: resolvedModel, repository, createSheet, content: TreatmentSeriesSection
// inlined: pageContent, HLLayout.cardGap 1 of 2: the page draws what follows, with its own gap
// inlined: HLCard: HLObjectCard
