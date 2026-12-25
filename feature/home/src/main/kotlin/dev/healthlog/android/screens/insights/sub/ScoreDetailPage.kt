package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import dev.healthlog.android.designsystem.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLChartRole
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLInsightProse
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLScoreRing
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSparkline
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlScoreBand
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.repositories.series
import dev.healthlog.android.screens.dashboard.target
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.localized

/** The one page of every score: its ring, the words of the server, what counts, its course, and what it is. */
@Composable
fun ScoreDetailPage(
    model: ScoreDetailModel,
    sourcesTopic: MedicalSourceTopic,
    /** A tap on a row that leads somewhere. Null draws every row plain. */
    onSelect: ((ScoreDetailModel.Target) -> Unit)? = null,
    extras: @Composable () -> Unit = {},
) = HLPage(Modifier.testTag("insights.scoreSheet.${model.id}")) {
    Head(model)
    for (section in model.sections) {
        when (section) {
            ScoreDetailModel.Section.explanation -> Explanation(model)
            ScoreDetailModel.Section.contributors -> Counts(model) {
                HLCard(layout = HLCardLayout.rows) { for (row in model.rows) ScoreDetailRow(row, onSelect) }
            }
            ScoreDetailModel.Section.breakdownNote -> Counts(model) {
                HLCard(modifier = Modifier.testTag("insights.scoreSheet.breakdownNote")) {
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) { for (line in model.breakdownNote) Text(line, HLTextRole.factLabel) }
                }
            }
            ScoreDetailModel.Section.course -> model.course?.let { Course(it) }
            ScoreDetailModel.Section.whatIs -> {
                extras()
                WhatIs(model, sourcesTopic)
            }
        }
    }
}

@Composable
private fun Head(model: ScoreDetailModel) {
    val ring = model.ring ?: return
    HLCard(modifier = Modifier.testTag("insights.scoreSheet.ring")) {
        HLAdaptiveStack(Modifier.fillMaxWidth(), spacing = HLSpace.md) { row ->
            val centred = if (row == null) Modifier else with(row) { Modifier.align(Alignment.CenterVertically) }
            HLScoreRingLockup(
                ring.fraction, ring.value, ring.tone, ring.statement, centred, isLoad = ring.isLoad, diameter = HLScoreRingLockup.pageDiameter, accessibilityDetail = ring.spokenDetail,
            )
            model.origin.label?.let { Text(it, HLTextRole.rowTitle, centred.testTag("insights.scoreSheet.origin")) }
        }
    }
}

@Composable
private fun Explanation(model: ScoreDetailModel) = Column(Modifier.fillMaxWidth().testTag("insights.scoreSheet.assessment"), Arrangement.spacedBy(HLSpace.sm)) {
    if (model.ring == null) model.origin.label?.let { Text(it, HLTextRole.footnote, Modifier.testTag("insights.scoreSheet.origin")) }
    for (paragraph in model.explanation) HLInsightProse(paragraph)
}

/** The same heading and the same lines under it, whether rows stand there or the sentence in their place. */
@Composable
private fun Counts(model: ScoreDetailModel, card: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
    HLSectionHeader(model.contributorsHeading, rank = HLSectionRank.area)
    card()
    for (note in model.footnotes) Text(note, HLTextRole.rowSubtitle)
}

@Composable
private fun Course(course: ScoreCourse) = HLCard(modifier = Modifier.testTag("insights.scoreSheet.course")) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        HLSparkline(course.series, Modifier.fillMaxWidth().height(HLChartStyle.height(HLChartRole.course)), minimumSpan = 100.0)
        Text(course.caption, HLTextRole.footnote)
    }
}

@Composable
private fun WhatIs(model: ScoreDetailModel, topic: MedicalSourceTopic) = HLCard(model.whatIsTitle, style = HLCardStyle.outline) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        model.whatIs?.let { Text(it, HLTextRole.factLabel) }
        model.caveat?.let { Text(it, HLTextRole.footnote) }
        HLSourcesLink(topic)
    }
}

/** One value that counts: its ring, its name with its share, its number in the band of the ring. */
@Composable
private fun ScoreDetailRow(row: ScoreDetailModel.Row, onSelect: ((ScoreDetailModel.Target) -> Unit)?) {
    val target = row.target.takeIf { onSelect != null }
    val spoken = Modifier.testTag("insights.scoreSheet.contributor.${row.id}")
    val content = @Composable { modifier: Modifier ->
        HLRow(
            row.label, modifier, detail = row.detail, value = row.valueText,
            valueTint = hlScoreBand(row.tone.band.takeIf { row.fraction != null }, HLText.primary),
        ) {
            HLScoreRing(row.fraction ?: 0.0, 26.dp, Modifier.clearAndSetSemantics {}, tone = if (row.fraction == null) HLScoreRingTone.Empty else row.tone, compact = true)
        }
    }
    if (target != null && onSelect != null) {
        HLRowButton({ onSelect(target) }, spoken.clearAndSetSemantics {
            contentDescription = row.spokenLabel
            role = Role.Button
            onClick(localized("Double-tap to open detail view")) { onSelect(target); true }
            testTag = "insights.scoreSheet.contributor.${row.id}"
        }) { content(Modifier) }
    } else {
        content(Modifier.clearAndSetSemantics {
            contentDescription = row.spokenLabel
            testTag = "insights.scoreSheet.contributor.${row.id}"
        })
    }
}

/** The page a tapped score opens, whichever score it is. */
@Composable
fun InsightsScoreDetailRoute(detail: InsightsScoreCardDetail, container: AppContainer, doors: InsightsDoors) = when (detail) {
    is InsightsScoreCardDetail.Derived -> WellnessScoreDetailSheet(detail.metric, container, doors)
    InsightsScoreCardDetail.HealthScore -> InsightsHealthScoreSheet(container, doors)
}

// inlined: navigationTitle, hlSheetStack: HLSheetScaffold of the two sheets
// inlined: head, explanation, contributors, breakdownNote, footnotes, course, whatIs: private functions above
// inlined: onSelectMetric, onSelectMood: InsightsDoors
// inlined: courseHeight: height of the chart above
// inlined: hlSheetStack: HLSheetScaffold
// omitted: hlContainerGap: spacing of a wide window
// inlined: HLLayout.cardGap 1 of 4: Counts holds the column of both
