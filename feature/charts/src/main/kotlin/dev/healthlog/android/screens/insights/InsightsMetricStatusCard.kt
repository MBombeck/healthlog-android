package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSourcesGuidelineCaption
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSparkline
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.RangeBandRow
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.shortTitle

object InsightsMetricStatusCard {
    /** Everything the card shows. A part that is null is not drawn. */
    data class Descriptor(
        val title: String,
        val guidelineCaption: String?,
        val chipLabel: String?,
        val chipTone: HLBadge.Tone,
        val headlineValue: String?,
        val unitCaption: String,
        /** 0 to 100. */
        val pctInTarget: Int?,
        val targetBandCaption: String?,
        val identifierSuffix: String,
        /** A short form for the one line of the head. */
        val shortTitle: String? = null,
        /** Behind the guideline: its name opens the sources. */
        val sourcesTopic: MedicalSourceTopic? = null,
        /** Belongs to [chipLabel] and never stands without it. */
        val chipCaption: String? = null,
        /** The window of [pctInTarget]. */
        val inTargetWindowLabel: String? = null,
        /** The course of a metric that has neither a range nor a share of days in it. */
        val sparklineValues: List<Double>? = null,
    ) {
        val hasAnyContent: Boolean
            get() = chipLabel != null || headlineValue != null || pctInTarget != null || targetBandCaption != null || showsSparkline
        val showsSparkline: Boolean
            get() = pctInTarget == null && (sparklineValues?.size ?: 0) >= 2
    }

    /** The card in one sentence. The qualifier follows the category it qualifies. */
    fun accessibilityLabel(`for`: Descriptor): String {
        val parts = mutableListOf(`for`.title)
        `for`.guidelineCaption?.let { parts += it }
        if (`for`.chipLabel != null) {
            parts += `for`.chipLabel
            `for`.chipCaption?.let { parts += it }
        }
        `for`.headlineValue?.let { parts += if (`for`.unitCaption.isEmpty()) it else "$it ${`for`.unitCaption}" }
        return parts.joinToString(". ")
    }
}

/** The status of a metric: its category, the 30-day average and how much of it lay in the target. */
@Composable
fun InsightsMetricStatusCard(descriptor: InsightsMetricStatusCard.Descriptor, modifier: Modifier = Modifier) {
    if (!descriptor.hasAnyContent) return
    val spoken = InsightsMetricStatusCard.accessibilityLabel(descriptor)
    HLCard(modifier = modifier.testTag("insights.metric.statusCard.${descriptor.identifierSuffix}").semantics { contentDescription = spoken }) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            headerRow(descriptor)
            if (descriptor.chipLabel != null && descriptor.chipCaption != null) {
                Text(descriptor.chipCaption, font = Font.hlCaption2, foregroundStyle = HLText.secondary)
            }
            if (descriptor.headlineValue != null) {
                HLFactRow(
                    localizedString("30-day average"),
                    if (descriptor.unitCaption.isEmpty()) descriptor.headlineValue else "${descriptor.headlineValue} ${descriptor.unitCaption}",
                )
            }
            if (descriptor.pctInTarget != null) RangeBandRow(share = descriptor.pctInTarget, window = descriptor.inTargetWindowLabel)
            if (descriptor.targetBandCaption != null) Text(descriptor.targetBandCaption, HLTextRole.footnote)
            if (descriptor.showsSparkline) {
                val trend = localizedString("Trend")
                HLSparkline(descriptor.sparklineValues.orEmpty(), Modifier.fillMaxWidth().height(HLChartStyle.heightCompact).semantics { contentDescription = trend })
            }
        }
    }
}

@Composable
private fun headerRow(descriptor: InsightsMetricStatusCard.Descriptor) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Text(
            descriptor.shortTitle ?: descriptor.title,
            HLTextRole.tileLabel,
            Modifier.alignByBaseline().semantics { contentDescription = descriptor.title },
        )
        if (descriptor.guidelineCaption != null) {
            HLSourcesGuidelineCaption(descriptor.guidelineCaption, descriptor.sourcesTopic, Modifier.alignByBaseline())
        }
        Spacer(Modifier.weight(1f))
        if (descriptor.chipLabel != null) HLBadge(descriptor.chipLabel, Modifier.alignByBaseline(), tone = descriptor.chipTone)
    }
}
// omitted: chipCaptionRow: one condition each, above
// inlined: headlineRow: one condition each, above
