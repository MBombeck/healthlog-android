package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.designsystem.year
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.screens.charts.fill
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.RangeChange
import dev.healthlog.android.stores.trend
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import kotlin.math.abs

/**
 * What the period changed, in one line under the chart. The server's own
 * change comes first; only for an old server the drawn points are compared,
 * without a verdict. With nothing to compare there is no line.
 */
data class MetricRangeDelta(
    val source: Source,
    val range: ChartDetailRange,
    /** As exact as the metric, see `detailFractionDigits`. */
    val fractionDigits: IntRange = 0..1,
) {
    sealed interface Source {
        /** From the first to the last day, in the account's unit. */
        data class Server(val delta: Double, val unit: String, val sentiment: TrendSentiment) : Source

        /** The later half of the points against the earlier one. */
        data class OwnComparison(val points: List<SeriesPoint>) : Source

        /** The server's comparison with the window before. */
        data class PriorWindow(val delta: Double, val unit: String, val trend: TrendIndicator) : Source
    }

    data class Result(
        /** "+3%", "−1.4 mmHg", "±0%" */
        val deltaText: String,
        val symbol: String,
        /** Of the own comparison only. */
        val percent: Double?,
        val sentiment: Sentiment,
        val comparesPriorWindow: Boolean = false,
    )
    // omitted: tint: grey whatever the verdict, see the body

    enum class Sentiment { favourable, adverse, neutral }

    companion object {
        fun suffix(`for`: Result, range: ChartDetailRange): String =
            if (`for`.comparesPriorWindow) priorLabel(range) else localized("insights.metric.rangeDelta.sinceFirstDay")

        /** A phrase for each, no language builds it from the name of the range. */
        fun priorLabel(`for`: ChartDetailRange): String = when (`for`) {
            ChartDetailRange.day -> localized("insights.metric.rangeDelta.prior.day")
            ChartDetailRange.week -> localized("insights.metric.rangeDelta.prior.week")
            ChartDetailRange.month -> localized("insights.metric.rangeDelta.prior.month")
            ChartDetailRange.sixMonths -> localized("insights.metric.rangeDelta.prior.sixMonths")
            ChartDetailRange.year -> localized("insights.metric.rangeDelta.prior.year")
            ChartDetailRange.all -> localized("insights.metric.rangeDelta.prior.all")
        }

        /** The verdict is heard, also where it is not seen. */
        fun accessibilityText(result: Result, priorLabel: String): String {
            val spoken = when (result.sentiment) {
                Sentiment.favourable -> TrendSentiment.positive
                Sentiment.adverse -> TrendSentiment.negative
                Sentiment.neutral -> TrendSentiment.neutral
            }
            val base = "${result.deltaText} $priorLabel"
            return spoken.spokenClause?.let { "$base, $it" } ?: base
        }

        fun resolve(source: Source, fractionDigits: IntRange = 0..1): Result? = when (source) {
            is Source.Server -> resolveServer(source.delta, source.unit, source.sentiment, fractionDigits)
            is Source.OwnComparison -> resolve(source.points)
            is Source.PriorWindow -> resolvePriorWindow(source.delta, source.unit, source.trend, fractionDigits)
        }

        /** What the text shows, so a change that reads as zero is one. */
        private fun rounded(delta: Double, fractionDigits: IntRange): Double {
            val scale = if (fractionDigits.last == 2) 100 else 10
            return (delta * scale).rounded() / scale
        }

        private fun resolvePriorWindow(delta: Double, unit: String, trend: TrendIndicator, fractionDigits: IntRange): Result? {
            if (!delta.isFinite() || trend == TrendIndicator.unknown) return null
            val rounded = rounded(delta, fractionDigits)
            // The server calls a small change flat.
            val number = signed(rounded, flat = trend == TrendIndicator.flat || rounded == 0.0, fractionDigits)
            return Result(
                deltaText = if (unit.isEmpty()) number else "$number $unit",
                symbol = RangeChange(delta, sentiment = null, basis = RangeChange.Basis.priorWindow, trend = trend).symbol,
                percent = null,
                sentiment = Sentiment.neutral,
                comparesPriorWindow = true,
            )
        }

        private fun resolveServer(delta: Double, unit: String, sentiment: TrendSentiment, fractionDigits: IntRange): Result? {
            if (!delta.isFinite()) return null
            val rounded = rounded(delta, fractionDigits)
            val number = signed(rounded, flat = rounded == 0.0, fractionDigits)
            return Result(
                deltaText = if (unit.isEmpty()) number else "$number $unit",
                symbol = if (rounded == 0.0) "minus" else if (rounded > 0) "arrow.up" else "arrow.down",
                percent = null,
                sentiment = when (sentiment) {
                    TrendSentiment.positive -> Sentiment.favourable
                    TrendSentiment.negative -> Sentiment.adverse
                    TrendSentiment.neutral, TrendSentiment.unknown -> Sentiment.neutral
                },
            )
        }

        private fun signed(rounded: Double, flat: Boolean, fractionDigits: IntRange): String {
            val magnitude = HLValueFormat.number(abs(rounded), fractionDigits = fractionDigits)
            return (if (flat) "±" else if (rounded > 0) "+" else "−") + magnitude
        }

        /** Null without two points on either side of the middle, or with a mean of zero before it. */
        fun resolve(points: List<SeriesPoint>): Result? {
            val sorted = points.sortedBy { it.at }
            if (sorted.size < 4) return null
            val first = sorted.first().at
            val last = sorted.last().at
            if (first >= last) return null
            val midpoint = first.addingTimeInterval(last.timeIntervalSince(first) / 2)
            val (prior, current) = sorted.partition { it.at < midpoint }
            if (prior.size < 2 || current.size < 2) return null
            fun mean(part: List<SeriesPoint>) = part.fold(0.0) { sum, point -> sum + point.value } / part.size
            val meanPrior = mean(prior)
            if (meanPrior == 0.0) return null
            val percent = ((mean(current) - meanPrior) / abs(meanPrior) * 100 * 10).rounded() / 10
            return Result(format(percent), symbol(percent), percent, Sentiment.neutral, comparesPriorWindow = true)
        }

        fun format(percent: Double): String {
            if (abs(percent) < 0.05) return localized("insights.metric.rangeDelta.flat")
            // The language places the sign: "+4,2 %", "+4.2%".
            return (if (percent > 0) "+" else "−") + HLNumberFormat.percentFormattedNumber(HLValueFormat.number(abs(percent), fractionDigits = 0..1))
        }

        fun symbol(`for`: Double): String = if (abs(`for`) < 0.05) "minus" else if (`for` > 0) "arrow.up" else "arrow.down"
    }
}

/** The body of the view: one line, from the accessibility sizes on two that wrap. */
@Composable
fun MetricRangeDelta(delta: MetricRangeDelta, modifier: Modifier = Modifier) {
    val result = MetricRangeDelta.resolve(delta.source, delta.fractionDigits) ?: return
    val wraps = LocalDynamicTypeSize.current.isAccessibilitySize
    val suffix = MetricRangeDelta.suffix(result, delta.range)
    val spoken = MetricRangeDelta.accessibilityText(result, priorLabel = suffix)
    val ink = HLText.secondary
    val lines = if (wraps) null else 1
    val whole = modifier.fillMaxWidth().clearAndSetSemantics {
        testTag = "insights.metric.rangeDelta"
        contentDescription = spoken
    }
    val figure = @Composable { figureModifier: Modifier ->
        Row(figureModifier, horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
            Image(result.symbol, Modifier.alignByBaseline(), HLTextRole.note.font, ink)
            Text(result.deltaText, Modifier.alignByBaseline(), HLTextRole.note.font.monospacedDigit(), ink, lineLimit = lines)
        }
    }
    if (wraps) {
        Column(whole, verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
            figure(Modifier)
            Text(suffix, HLTextRole.note)
        }
    } else {
        Row(whole, horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
            figure(Modifier.alignByBaseline())
            Text(suffix, HLTextRole.note, Modifier.weight(1f, fill = false).alignByBaseline(), lineLimit = lines)
        }
    }
}
