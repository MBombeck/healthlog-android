package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.TrendDirection
import dev.healthlog.android.models.TrendDirectionSentiment
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.util.localized
import kotlin.math.abs

internal object MoodHeroSummary {
    /** "+0.4 vs last month". Null without a month before. */
    fun deltaLine(insights: MoodInsights): String? {
        val average = insights.avg30 ?: return null
        val prior = insights.avg30PriorPeriod ?: return null
        val delta = average - prior
        val magnitude = HLValueFormat.number(abs(delta), fractionDigits = 1..1)
        return localized("%@ vs last month", if (delta >= 0) "+$magnitude" else "−$magnitude")
    }

    fun accessibilityValue(insights: MoodInsights, verdict: TrendDirectionSentiment?): String = buildList {
        insights.latestScore?.let { add(localized("Latest %@", MoodCopy.scoreLabel(it))) }
        insights.avg30?.let { add(localized("30-day average %@", HLValueFormat.number(it, fractionDigits = 1..1))) }
        spokenDirection(insights.trendDirection)?.let {
            add(localized("trend %@", it))
            spokenVerdict(insights.trendDirection, verdict)?.let(::add)
        }
        deltaLine(insights)?.let(::add)
    }.joinToString(". ")

    /** Null where the server names no direction, or one this app does not know. */
    fun symbol(`for`: TrendDirection?): String? = when (`for`) {
        TrendDirection.up -> "arrow.up"
        TrendDirection.down -> "arrow.down"
        TrendDirection.stable -> "minus"
        TrendDirection.unknown, null -> null
    }

    fun indicator(`for`: TrendDirection?): TrendIndicator? = when (`for`) {
        TrendDirection.up -> TrendIndicator.up
        TrendDirection.down -> TrendIndicator.down
        TrendDirection.stable -> TrendIndicator.flat
        TrendDirection.unknown, null -> null
    }

    /** Coloured only where the server says which way is good. */
    fun glyphRole(direction: TrendDirection?, verdict: TrendDirectionSentiment?): TrendChip.ColorRole {
        val mode = mode(verdict) ?: return TrendChip.ColorRole.textSecondary
        val trend = indicator(direction) ?: return TrendChip.ColorRole.textSecondary
        return mode.colorRole(trend).takeIf { it != TrendChip.ColorRole.none } ?: TrendChip.ColorRole.textSecondary
    }

    fun spokenVerdict(direction: TrendDirection?, verdict: TrendDirectionSentiment?): String? = indicator(direction)?.let { mode(verdict)?.spokenClause(it) }

    private fun mode(verdict: TrendDirectionSentiment?) =
        if (verdict == null || verdict == TrendDirectionSentiment.unknown) null else TrendChip.Mode.ServerSentiment(verdict)

    fun spokenDirection(direction: TrendDirection?): String? = when (direction) {
        TrendDirection.up -> localized("rising")
        TrendDirection.down -> localized("falling")
        TrendDirection.stable -> localized("steady")
        TrendDirection.unknown, null -> null
    }
}

/** The latest mood in a word, its average, and what became of it in a month. */
@Composable
fun MoodHeroSummary(insights: MoodInsights, verdict: TrendDirectionSentiment? = null, modifier: Modifier = Modifier) {
    val title = localizedString("Current mood")
    val spoken = MoodHeroSummary.accessibilityValue(insights, verdict)
    HLCard(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = title
            stateDescription = spoken
        },
    ) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            Text(insights.latestScore?.let(MoodCopy::scoreLabel) ?: "—", font = HLValueSize.hero.numberFont, foregroundStyle = HLText.primary)
            insights.avg30?.let {
                Text(
                    localizedString("Ø 30d %@", HLValueFormat.number(it, fractionDigits = 1..1)),
                    font = HLTextRole.rowSubtitle.font.monospacedDigit(), foregroundStyle = HLTextRole.rowSubtitle.color,
                )
            }
            MoodHeroSummary.deltaLine(insights)?.let { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    MoodHeroSummary.symbol(insights.trendDirection)?.let {
                        Image(it, font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = MoodHeroSummary.glyphRole(insights.trendDirection, verdict).color)
                    }
                    Text(line, font = HLTextRole.footnote.font.monospacedDigit(), foregroundStyle = HLTextRole.footnote.color)
                }
            }
        }
    }
}

// inlined: latestLabel, trendLine, glyphColor: in the card
