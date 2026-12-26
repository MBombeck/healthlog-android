package dev.healthlog.android.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLInsightProse
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.relativeTime
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.repositories.MetricStatusDTO
import java.time.Instant

/** The face of the assessment. */
sealed interface AssessmentCardState {
    data object Suppressed : AssessmentCardState
    data object Loading : AssessmentCardState
    data object Failed : AssessmentCardState
    data class Ready(val text: String, val cached: Boolean, val updatedAt: Instant?) : AssessmentCardState
}

object AssessmentCard {
    /** Only what the server has to say. No provider, no readings and an empty text show nothing. */
    fun resolveState(assessment: MetricStatusDTO?, isLoading: Boolean, failed: Boolean): AssessmentCardState {
        if (assessment == null) {
            return if (isLoading) AssessmentCardState.Loading else if (failed) AssessmentCardState.Failed else AssessmentCardState.Suppressed
        }
        val text = assessment.text
        return when {
            !assessment.hasProvider -> AssessmentCardState.Suppressed
            // The last good text wins over a new one on its way.
            assessment.hasReadyText && text != null -> AssessmentCardState.Ready(text, assessment.cached, assessment.updatedAt)
            assessment.insufficient -> AssessmentCardState.Suppressed
            assessment.isPreparing -> if (failed) AssessmentCardState.Failed else AssessmentCardState.Loading
            else -> AssessmentCardState.Suppressed
        }
    }
}

/** The server's assessment of the metric under its heading, as text on the page and not in a card. */
@Composable
fun AssessmentCard(assessment: MetricStatusDTO?, isLoading: Boolean, failed: Boolean = false) {
    val state = AssessmentCard.resolveState(assessment, isLoading, failed)
    if (state == AssessmentCardState.Suppressed) return
    HLSectionHeader(localizedString("insights.metric.assessment.title"), rank = HLSectionRank.area)
    when (state) {
        AssessmentCardState.Suppressed -> Unit
        AssessmentCardState.Loading -> AssessmentSkeleton()
        AssessmentCardState.Failed -> Text(
            localizedString("Couldn't load the assessment. Pull down to refresh."),
            Modifier.fillMaxWidth().testTag("insights.metric.assessment.failed"), Font.hlBody, HLText.secondary,
        )
        is AssessmentCardState.Ready -> AssessmentBody(state)
    }
}

@Composable
private fun AssessmentBody(state: AssessmentCardState.Ready) {
    val spoken = localizedString("AI finding: %@", state.text)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLInsightProse(state.text, Modifier.semantics { contentDescription = spoken })
        // Where the text comes from and what it rests on share a line while it holds both.
        ViewThatFits(
            forms = listOf<@Composable () -> Unit>(
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                        provenance(state)
                        HLSourcesLink(MedicalSourceTopic.AiAssistant)
                    }
                },
                {
                    Column {
                        provenance(state)
                        HLSourcesLink(MedicalSourceTopic.AiAssistant)
                    }
                },
            ),
        )
    }
}

@Composable
private fun provenance(state: AssessmentCardState.Ready) {
    val label = localizedString("insights.metric.assessment.aiLabel")
    val created = localizedString("insights.briefingHero.generatedPrefix").lowercase(LocalConfiguration.current.locales[0])
    val words = if (state.updatedAt == null) label else "$label, $created ${HLDateFormat.relativeTime(state.updatedAt)}"
    val cached = localizedString("Cached")
    Row(
        Modifier.testTag("insights.metric.assessment.generated").semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(words, HLTextRole.footnote, Modifier.weight(1f, fill = false), lineLimit = 2, minimumScaleFactor = 0.85f)
        if (state.cached) {
            Image("tray.and.arrow.down", Modifier.semantics { contentDescription = cached }, HLTextRole.footnote.font, HLTextRole.footnote.color)
        }
    }
}

/** Three quiet lines in the shape the text will have. Nothing moves. */
@Composable
private fun AssessmentSkeleton() {
    val spoken = localizedString("Preparing the assistant's explanation")
    Column(Modifier.fillMaxWidth().semantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        repeat(3) { index ->
            Box(
                (if (index == 2) Modifier.width(180.dp) else Modifier.fillMaxWidth())
                    .height(12.dp)
                    .background(HLSurface.tertiary, RoundedRectangle(HLRadius.xs)),
            )
        }
    }
}
// omitted: state, State: one function each here, above
// inlined: section: one function each here, above
