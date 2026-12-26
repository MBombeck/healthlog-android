package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRoleSpec.Tone
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.HLValueText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monotonePath
import dev.healthlog.android.designsystem.relativeShort
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One record in the grid. A tap opens the page of its measure; sharing stands behind a long press. A record of no known measure is shared by the tap. */
@Composable
fun RecordCard(record: PersonalRecord, units: UnitPreferences, openMetric: (MetricKind) -> Unit, modifier: Modifier = Modifier, share: (PersonalRecord) -> Unit) {
    val action = RecordCard.tapAction(record)
    val tap = {
        when (action) {
            is RecordCard.TapAction.OpenMetric -> openMetric(action.kind)
            RecordCard.TapAction.Share -> share(record)
        }
    }
    val spoken = RecordCard.spoken(record, units)
    val hint = localizedString(if (action is RecordCard.TapAction.OpenMetric) "records.card.a11y.opensMetric" else "Tap to share this record.")
    val shareWord = localizedString("Share record")
    ContextMenu({ Button(shareWord, "square.and.arrow.up") { share(record) } }, modifier) {
        Button(
            tap,
            Modifier.fillMaxSize().clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick(hint) { tap(); true }
                customActions = listOf(CustomAccessibilityAction(shareWord) { share(record); true })
            },
            style = HLPressableButtonStyle.hlRow,
        ) { Card(record, units) }
    }
}

@Composable
private fun Card(record: PersonalRecord, units: UnitPreferences) = HLCard(modifier = Modifier.fillMaxHeight()) {
    Column(Modifier.fillMaxWidth().heightIn(min = 168.dp), Arrangement.spacedBy(HLSpace.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Image(record.glyphName, font = Font.hlIcon(HLIconSize.lg))
            HLCardLabel(record.slotLabel)
        }
        // A five-digit step count with its unit is wider than half a page: it shrinks instead of ending in "…".
        HLValueText(record.base.displayValue(units), HLUnit.of(record.base.displayUnit(units)), size = HLValueSize.tile, fractionDigits = 0..1, minimumScaleFactor = 0.6f)
        // Without a course its place stays, so the cards of a row are alike.
        Box(Modifier.fillMaxWidth().height(HLChartStyle.heightCompact)) { if (record.sparklineValues.size >= 2) Course(record) }
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            Text(HLDateFormat.relativeShort(record.base.achievedAt), font = Font.hlCaption, foregroundStyle = HLText.secondary)
            val delta = record.delta
            if (delta != null) {
                val style = RecordCard.deltaStyle(delta, record.base.direction)
                HLBadge(RecordCard.deltaLabel(delta), icon = style.symbol, tone = style.tone)
            } else {
                HLBadge(localizedString("New record!"), icon = "sparkles")
            }
        }
    }
}

@Composable
private fun Course(record: PersonalRecord) {
    val ink = HLText.primary
    val domain = RecordCard.yDomain(record.sparklineValues)
    Canvas(Modifier.fillMaxSize()) {
        val values = record.sparklineValues
        val points = values.mapIndexed { index, value ->
            Offset(size.width * index / (values.size - 1), (size.height * (domain.endInclusive - value) / (domain.endInclusive - domain.start)).toFloat())
        }
        drawPath(monotonePath(points), ink, style = Stroke(HLChartStyle.lineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        record.peakIndex?.let(points::getOrNull)?.let { drawCircle(ink, sqrt(HLChartStyle.latestPointSymbolSize / PI).toFloat().dp.toPx(), it) }
    }
}

object RecordCard {
    sealed interface TapAction {
        data class OpenMetric(val kind: MetricKind) : TapAction

        data object Share : TapAction
    }

    data class DeltaStyle(val symbol: String?, val tone: HLBadge.Tone)

    fun tapAction(`for`: PersonalRecord): TapAction = `for`.kind?.takeIf { it != MetricKind.unknown }?.let { TapAction.OpenMetric(it) } ?: TapAction.Share

    /** The arrow says where the value went, the colour whether that is better. No change has neither. */
    fun deltaStyle(delta: PersonalRecord.Delta, direction: PersonalRecordDTO.Direction = PersonalRecordDTO.Direction.max): DeltaStyle {
        val shown = delta.percent?.let { (it * 100).rounded() } ?: delta.absolute
        if (shown == 0.0) return DeltaStyle(null, HLBadge.Tone.neutral)
        val symbol = if (shown > 0) "arrow.up" else "arrow.down"
        val better = when (direction) {
            PersonalRecordDTO.Direction.max -> shown > 0
            PersonalRecordDTO.Direction.min -> shown < 0
            PersonalRecordDTO.Direction.unknown -> return DeltaStyle(symbol, HLBadge.Tone.neutral)
        }
        return DeltaStyle(symbol, if (better) HLBadge.Tone.success else HLBadge.Tone.warning)
    }

    /** In percent, and for less than half a percent the step itself: "+0 %" says nothing about a new best. */
    fun deltaLabel(delta: PersonalRecord.Delta): String {
        val percent = delta.percent?.times(100)?.rounded()
        if (percent != null && abs(percent) >= 1) return localized("records.delta.vsPrevious %@", (if (percent >= 0) "+" else "") + HLNumberFormat.percent(percent.toInt()))
        return (if (delta.absolute >= 0) "+" else "") + HeroRecordCard.number(delta.absolute)
    }

    internal fun yDomain(values: List<Double>): ClosedFloatingPointRange<Double> {
        val lo = values.min()
        val hi = values.max()
        if (hi <= lo) return (lo - 0.5)..(lo + 0.5)
        val pad = (hi - lo) * 0.1
        return (lo - pad)..(hi + pad)
    }

    internal fun spoken(record: PersonalRecord, units: UnitPreferences): String {
        val change = record.delta?.let { localized("records.a11y.change %@", deltaLabel(it)) } ?: localized("records.a11y.newRecord")
        val value = "${HeroRecordCard.number(record.base.displayValue(units))} ${record.base.displayUnit(units)}"
        return localized("%@: %@, reached on %@. %@", record.slotLabel, value, HLDateFormat.date(record.base.achievedAt), change)
    }
}

/** The name the record carries itself, else that of its measure. */
internal val PersonalRecord.slotLabel: String
    get() = base.metricSlot?.ifEmpty { null } ?: MetricTypeLocalisation.label(forType = base.metricType)

// inlined: RecordMetricDestination: openMetric
// inlined: card, header, valueRow, sparklineRow, sparklineChart, footer, deltaChip, tint, metricLabel, formattedValue, unitLabel, relativeDateLabel, numberFormatter: in Card
// inlined: onTap, InsightsMetricScreen: `share` and `openMetric`
// omitted: t_index_39c3, t_value_8e37: names of the marks for Audio Graphs of iOS; the card speaks for its line
