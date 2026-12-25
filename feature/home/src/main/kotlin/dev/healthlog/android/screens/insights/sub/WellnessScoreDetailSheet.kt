package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.dashboard.target
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.observed

/** The page of a derived score, in the sheet its tile opens. */
@Composable
fun WellnessScoreDetailSheet(dto: DerivedMetricDTO, container: AppContainer, doors: InsightsDoors) {
    val store = container.overview.derivedInsightsStore
    val dismiss = LocalDismiss.current
    val title = InsightsDerivedCopy.title(dto.metric)
    var loadedAssessment by remember(dto.metric) { mutableStateOf<DerivedMetricDTO.Assessment?>(null) }
    val featureKeys = ServerFeatureKeys.observed.value
    val showsTimeline = ScoreTimelineModel.serves(dto.metric, contract = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreDetailV2, stored = featureKeys))
    LaunchedEffect(dto.metric) {
        // The page "History" shows no assessment.
        if (!showsTimeline && WellnessScorePresentation.isAssessable(dto.metric)) store.fetchSingle(dto.metric)?.assessment?.let { loadedAssessment = it }
    }
    val open = { target: ScoreDetailModel.Target ->
        dismiss()
        when (target) {
            ScoreDetailModel.Target.Mood -> doors.openMood()
            is ScoreDetailModel.Target.Metric -> doors.openMetric(target.kind)
        }
    }
    HLSheetScaffold(title, size = if (showsTimeline) HLSheetSize.Wide else HLSheetSize.Standard) {
        if (showsTimeline) {
            ScoreTimelineHost(dto.metric, title, MedicalSourceTopic.DerivedScore(dto.metric), store, onSelect = open)
        } else {
            val model = ScoreDetailModel.derived(
                dto, assessment = loadedAssessment ?: dto.assessment, contract = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin, stored = featureKeys),
            ).adding(ScoreDetailModel.morningDetails(dto.metric, container.overview.dailyDigestStore.morning))
            ScoreDetailPage(model, MedicalSourceTopic.DerivedScore(dto.metric), onSelect = open)
        }
    }
}

// omitted: canOpenMood, onSelectMetric, onSelectMood: the doors always lead there; the module of the mood closes its page itself
// omitted: pageHeight, hlPageSheetHeight: a sheet as wide as its page on the iPad
