package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.healthlog.android.models.TrendDirectionSentiment
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment

object TrendChip {
    enum class ColorRole {
        statusOK,
        statusBad,
        textSecondary,
        none,
        ;

        val color: Color
            get() = when (this) {
                statusOK -> HLColor.statusOK
                statusBad -> HLColor.statusBad
                textSecondary, none -> HLText.secondary
            }
    }

    /** Where the colour of an arrow comes from: from the server, or it has none. */
    sealed interface Mode {
        data object Neutral : Mode

        /** Which way a change counts. */
        data class ServerSentiment(val sentiment: TrendDirectionSentiment) : Mode

        /** The verdict on this very change. */
        data class ServerVerdict(val verdict: TrendSentiment) : Mode

        fun colorRole(`for`: TrendIndicator): ColorRole {
            val change = change(`for`) ?: return ColorRole.none
            return when (this) {
                Neutral -> ColorRole.textSecondary
                is ServerSentiment -> when (sentiment.tone(change)) {
                    TrendDirectionSentiment.ChangeTone.favorable -> ColorRole.statusOK
                    TrendDirectionSentiment.ChangeTone.adverse -> ColorRole.statusBad
                    TrendDirectionSentiment.ChangeTone.neutral -> ColorRole.textSecondary
                }
                is ServerVerdict -> colorRole(verdict)
            }
        }

        /** The colour in words. Null where it says nothing. */
        fun spokenClause(`for`: TrendIndicator): String? = when (colorRole(`for`)) {
            ColorRole.statusOK -> TrendSentiment.positive.spokenClause
            ColorRole.statusBad -> TrendSentiment.negative.spokenClause
            ColorRole.textSecondary, ColorRole.none -> null
        }

        companion object {
            fun change(`for`: TrendIndicator): TrendDirectionSentiment.Change? = when (`for`) {
                TrendIndicator.up -> TrendDirectionSentiment.Change.rising
                TrendIndicator.down -> TrendDirectionSentiment.Change.falling
                TrendIndicator.flat -> TrendDirectionSentiment.Change.level
                TrendIndicator.unknown -> null
            }
        }
    }

    /** A word this app does not know paints nothing. */
    fun colorRole(`for`: TrendSentiment): ColorRole = when (`for`) {
        TrendSentiment.positive -> ColorRole.statusOK
        TrendSentiment.negative -> ColorRole.statusBad
        TrendSentiment.neutral, TrendSentiment.unknown -> ColorRole.textSecondary
    }

    /** A steady trend has no arrow. */
    fun symbolName(`for`: TrendIndicator): String? = when (`for`) {
        TrendIndicator.up -> "arrow.up"
        TrendIndicator.down -> "arrow.down"
        TrendIndicator.flat, TrendIndicator.unknown -> null
    }
}

/** The small arrow beside a value, in the colour of the server's verdict. */
@Composable
fun TrendChip(trend: TrendIndicator, modifier: Modifier = Modifier, mode: TrendChip.Mode = TrendChip.Mode.Neutral) {
    val symbol = TrendChip.symbolName(trend) ?: return
    Image(symbol, modifier.clearAndSetSemantics {}, Font.hlIcon(HLIconSize.xs, Font.Weight.bold), mode.colorRole(trend).color)
}

// omitted: dashboardTrend, shownTrend, spokenVerdictSuffix, spokenTrendWithVerdict: of the tiles of the start page, with them
// inlined: foregroundColor, colorRole, spokenClause: of the mode
