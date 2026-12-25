package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChart
import dev.healthlog.android.designsystem.HLChartAX
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.accessibilityChartDescriptor
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.SleepStageBreakdownDTO
import dev.healthlog.android.models.SleepStageComposition
import dev.healthlog.android.models.SleepStageNight
import dev.healthlog.android.screens.insights.SleepDurationFormat
import dev.healthlog.android.screens.insights.SleepNightDay
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

/** The stages of the last nights, a bar for each night, and what share each stage has. */
@Composable
fun SleepStageCompositionCard(breakdown: SleepStageBreakdownDTO, rangeDays: Int = SleepStageCompositionCard.maxNights) {
    if (SleepStageComposition.shares(SleepStageComposition.totals(breakdown.perNight)).isEmpty()) return
    val nights = SleepStageComposition.trailing(breakdown.perNight, days = SleepStageCompositionCard.nightCount(rangeDays))
    val shares = SleepStageComposition.shares(SleepStageComposition.totals(nights))
    HLSectionHeader(localizedString("sleep.composition.section"), rank = HLSectionRank.area)
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            if (nights.isEmpty() || shares.isEmpty()) {
                HLEmptyNote(localizedString("sleep.composition.noStages"))
            } else {
                chart(nights, shares)
                percentageRows(shares)
            }
            HLSourcesLink(MedicalSourceTopic.SleepRhythm)
        }
    }
}

object SleepStageCompositionCard {
    const val maxNights = 30

    /** How much of its day a bar fills, as Swift Charts draws it. */
    internal const val barShare = 0.8f

    fun nightCount(forRangeDays: Int): Int = forRangeDays.coerceIn(1, maxNights)

    /** The value axis counts minutes and speaks in hours. */
    fun hoursLabel(minutes: Double): String = (minutes / 60).toInt().toString()

    fun dated(nights: List<SleepStageNight>, timeZone: ZoneId = HLClock.zone()): List<Pair<SleepStageNight, Instant>> =
        nights.mapNotNull { night -> SleepNightDay.localAnchor(night.dayKey, timeZone)?.let { night to it } }

    /** From zero up to the longest night, in steps of whole hours. */
    fun axis(nights: List<SleepStageNight>): List<Double> {
        val longest = nights.maxOfOrNull { total(it) } ?: 0.0
        val step = listOf(60.0, 120.0, 180.0, 240.0).firstOrNull { longest / it <= 5 } ?: 360.0
        return (0..ceil(longest / step).toInt().coerceAtLeast(1)).map { it * step }
    }

    fun total(night: SleepStageNight): Double = SleepStageComposition.stackOrder.sumOf { night.stages[it] ?: 0 }.toDouble()
}

@Composable
private fun chart(nights: List<SleepStageNight>, shares: List<SleepStageComposition.Share>) {
    val dated = SleepStageCompositionCard.dated(nights)
    if (dated.isEmpty()) return
    val axis = SleepStageCompositionCard.axis(nights)
    val colors = SleepStageComposition.stackOrder.associateWith { SleepHypnogramScreen.color(it) }
    val title = localizedString("sleep.composition.a11y")
    val summary = shares.map { "${localizedString(it.stage.displayKey)} ${HLNumberFormat.percent(it.percent)}" }.joinToString(", ")
    val descriptor = HLChartAX.singleSeries(
        title = title,
        summary = summary,
        xAxisTitle = localizedString("sleep.composition.a11y.xAxis"),
        yAxisTitle = localizedString("sleep.composition.a11y.yAxis"),
        seriesName = localizedString("sleep.composition.a11y.series"),
        points = nights.mapIndexed { index, night -> HLChartAX.Point(index.toDouble(), SleepStageCompositionCard.total(night), SleepNightDay.label(night.dayKey) ?: night.dayKey) },
        yValueLabel = { localized("sleep.composition.a11y.minutes", it.toInt()) },
    )
    // A bar takes the day of its night.
    val calendar = Calendar(HLClock.zone())
    val end = calendar.dateByAddingDays(1, to = dated.last().second)
    HLChart(
        dates = dated.first().second..end,
        domain = axis.first()..axis.last(),
        ticks = axis,
        unit = localizedString("unit.hours.short"),
        modifier = Modifier.accessibilityChartDescriptor(descriptor),
        label = SleepStageCompositionCard::hoursLabel,
    ) { proxy ->
        val day = size.width / maxOf(1f, dated.first().second.until(end, ChronoUnit.HOURS) / 24f)
        val width = day * SleepStageCompositionCard.barShare
        for ((night, date) in dated) {
            var below = 0.0
            for (stage in SleepStageComposition.stackOrder) {
                val minutes = night.stages[stage]?.takeIf { it > 0 } ?: continue
                val top = proxy.y(below + minutes)
                drawRect(colors.getValue(stage), Offset(proxy.x(date) + (day - width) / 2, top), Size(width, proxy.y(below) - top))
                below += minutes
            }
        }
    }
}

@Composable
private fun percentageRows(shares: List<SleepStageComposition.Share>) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    for (share in shares) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(SleepHypnogramScreen.color(share.stage), RoundedCornerShape(HLRadius.xs)))
            Text(localizedString(share.stage.displayKey), Modifier.weight(1f), Font.hlFootnote, HLText.primary)
            Text(SleepDurationFormat.hoursMinutes(share.minutes), font = HLTextRole.footnote.font.monospacedDigit(), foregroundStyle = HLTextRole.footnote.color)
            Text(localizedString("sleep.composition.percent %lld", share.percent), font = HLTextRole.note.font.monospacedDigit(), foregroundStyle = HLTextRole.note.color)
        }
    }
}
// inlined: chartDescriptor, accessibilitySummary, datedNights, hasAnyStages, color: the chart above and SleepHypnogramScreen.color
// omitted: t_night_4e9f, t_minutes_4f84: names of the marks in Swift Charts, which nobody reads
