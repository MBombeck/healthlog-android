package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLOpacity
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.records.over
import dev.healthlog.android.repositories.summary

/** A record on a bar with the usual range of its measure. A tap says where the range comes from. */
@Composable
fun ComparisonBand(record: PersonalRecord, band: RecordBenchmarkBand, onTap: () -> Unit) {
    val spoken = localizedString(
        "records.comparison.a11y %@ %@ %@ %@ %@", record.kindLabel, band.formattedValue, RecordBenchmarkBand.format(band.low), band.formattedHigh, band.summary,
    )
    val hint = localizedString("records.comparison.a11yHint")
    Button(
        onTap,
        Modifier.testTag("records.comparison.${record.id}").clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            onClick(hint) { onTap(); true }
        },
        style = hlPressable(HLPressableButtonStyle.Hover.lift),
    ) {
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    Image("chart.bar.xaxis", font = Font.hlIcon(HLIconSize.rowAction), foregroundStyle = HLText.secondary)
                    Text(record.kindLabel, font = Font.hlSubhead.weight(Font.Weight.semibold), lineLimit = 1, minimumScaleFactor = 0.8f)
                }
                Bar(band)
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    Text(band.summary, HLTextRole.prose)
                    ViewThatFits(
                        forms = listOf(
                            { Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) { RangeText(band); Spacer(Modifier.weight(1f)); SourceText(band) } },
                            { Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) { RangeText(band); SourceText(band) } },
                        ),
                    )
                }
            }
        }
    }
}

object ComparisonBand {
    val trackHeight = 10.dp
    val tickWidth = 6.dp

    /** How far the own value stands out over the bar and under it. */
    internal val tickOverhang = 3.dp
}

@Composable
private fun Bar(band: RecordBenchmarkBand) {
    val track = HLSurface.tertiary
    val range = HLText.secondary.opacity(HLOpacity.surfaceTintStrong)
    val tick = HLAccent.userBrandTint
    Canvas(Modifier.fillMaxWidth().height(ComparisonBand.trackHeight + ComparisonBand.tickOverhang * 2)) {
        val inset = ComparisonBand.tickOverhang.toPx()
        val height = ComparisonBand.trackHeight.toPx()
        fun capsule(color: Color, from: Float, width: Float, over: Float = 0f) =
            drawRoundRect(color, Offset(from, inset - over), Size(width, height + 2 * over), CornerRadius(minOf(width, height + 2 * over) / 2))
        capsule(track, 0f, size.width)
        val low = band.position(band.low, size.width.toDouble())
        val high = band.position(band.high, size.width.toDouble())
        if (low != null && high != null) capsule(range, low.toFloat(), maxOf(0.0, high - low).toFloat())
        val own = band.position(band.value, size.width.toDouble())
        val width = ComparisonBand.tickWidth.toPx()
        if (own != null) capsule(tick, own.toFloat() - width / 2, width, over = inset)
    }
}

@Composable
private fun RangeText(band: RecordBenchmarkBand) =
    Text(localizedString("records.comparison.range %@", band.formattedRange), font = Font.hlCaption.monospacedDigit(), foregroundStyle = HLText.secondary)

@Composable
private fun SourceText(band: RecordBenchmarkBand) {
    if (band.sourceLabel.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs), verticalAlignment = Alignment.CenterVertically) {
        Text(band.sourceLabel, HLTextRole.footnote)
        Image("text.book.closed", font = Font.hlCaption2, foregroundStyle = HLTextRole.footnote.color)
    }
}

/** The name of the measure, the same for a comparison and the sheet behind it. */
internal val PersonalRecord.kindLabel: String
    get() = kind?.displayName ?: MetricTypeLocalisation.label(forType = base.metricType)

// inlined: formattedHigh: beside formattedValue in RecordBenchmarkBand
// inlined: accessibilityHint, header, bar, summary, metricLabel: in the card
