package dev.healthlog.android.screens.charts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.stores.RangeChange
import dev.healthlog.android.util.localized
import kotlin.math.abs

object HeroDeltaChip {
    /** The colour of the tile's arrow for the same verdict, so a tap on a green one never ends at a grey one. */
    fun tone(`for`: TrendSentiment?): HLBadge.Tone = when (`for`) {
        TrendSentiment.positive -> HLBadge.Tone.success
        TrendSentiment.negative -> HLBadge.Tone.critical
        TrendSentiment.neutral, TrendSentiment.unknown, null -> HLBadge.Tone.neutral
    }

    /** As exact as the value beside it, see `detailFractionDigits`. */
    fun label(delta: Double, unit: String, kind: MetricKind?, fractionDigits: IntRange = 0..1): String {
        if (kind != null) MetricDurationFormat.text(abs(delta), kind = kind)?.let { return it }
        val amount = "${HLValueFormat.number(abs(delta), fractionDigits = fractionDigits)} $unit"
        // The change of a pressure is the systolic one: the pill names it.
        return if (kind == MetricKind.bloodPressure) localized("chart.hero.change.systolic %@", amount) else amount
    }

    fun symbol(`for`: Double): String = if (`for` > 0) "arrow.up" else if (`for` < 0) "arrow.down" else "minus"

    fun accessibilityLabel(
        delta: Double,
        unit: String,
        sentiment: TrendSentiment?,
        basis: RangeChange.Basis?,
        fractionDigits: IntRange = 0..1,
    ): String {
        val number = HLValueFormat.number(delta, fractionDigits = fractionDigits)
        val base = when (basis) {
            RangeChange.Basis.firstToLastDay -> localized("chart.hero.change.firstToLastDay.a11y %@ %@", number, unit)
            RangeChange.Basis.priorHalf, RangeChange.Basis.priorWindow, null -> localized("Delta to the previous period: %@ %@", number, unit)
        }
        val clause = sentiment?.spokenClause ?: return base
        return "$base, $clause"
    }
}

/** The change of the window beside the page's one large figure. Coloured only where the server judged it. */
@Composable
fun HeroDeltaChip(
    delta: Double,
    unit: String,
    modifier: Modifier = Modifier,
    sentiment: TrendSentiment? = null,
    basis: RangeChange.Basis? = null,
    kind: MetricKind? = null,
    symbol: String? = null,
    fractionDigits: IntRange = 0..1,
) {
    val spoken = HeroDeltaChip.accessibilityLabel(delta, unit, sentiment, basis, fractionDigits)
    HLBadge(
        HeroDeltaChip.label(delta, unit, kind, fractionDigits),
        modifier.clearAndSetSemantics { contentDescription = spoken },
        icon = symbol ?: HeroDeltaChip.symbol(delta),
        tone = HeroDeltaChip.tone(sentiment),
    )
}

object YearOverYearRow {
    fun signed(delta: Double, unit: String, fractionDigits: IntRange): String {
        val number = HLValueFormat.number(abs(delta), fractionDigits = fractionDigits)
        val sign = if (delta > 0) "+" else if (delta < 0) "−" else "±"
        return if (unit.isEmpty()) sign + number else "$sign$number $unit"
    }
}

/** "1 year ago", with the change since. Both from the server. */
@Composable
fun YearOverYearRow(baseline: Double, delta: Double?, unit: String, fractionDigits: IntRange, modifier: Modifier = Modifier) {
    val value = HLValueFormat.number(baseline, fractionDigits = fractionDigits)
    val baselineText = if (unit.isEmpty()) value else "$value $unit"
    val spoken = if (delta == null) {
        localizedString("1 year ago: %@", baselineText)
    } else {
        localizedString("1 year ago: %@, change %@ %@", baselineText, HLValueFormat.number(delta, fractionDigits = fractionDigits), unit)
    }
    Row(
        modifier.fillMaxWidth().padding(top = HLSpace.xxs).clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(HLSpace.xs),
    ) {
        Text(localizedString("1 year ago"), Modifier.alignByBaseline(), Font.hlCaption, HLText.secondary)
        Text(baselineText, Modifier.alignByBaseline(), Font.hlCaption.weight(Font.Weight.semibold).monospacedDigit(), HLText.secondary)
        if (delta != null) Text(YearOverYearRow.signed(delta, unit, fractionDigits), Modifier.alignByBaseline(), Font.hlCaption.monospacedDigit(), HLText.secondary)
    }
}

// inlined: comparison: baseline, delta and unit of YearOverYearRow
