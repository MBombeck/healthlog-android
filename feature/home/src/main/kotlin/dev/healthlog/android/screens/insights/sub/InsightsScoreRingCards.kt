package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.bleeding
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString

/** One score of the row at the head: a ring, its name, at most one short line. The whole tile opens the page of the score. */
@Composable
fun InsightsScoreTile(
    model: InsightsScoreTileModel,
    modifier: Modifier = Modifier,
    ringDiameter: Dp = InsightsScoreTile.ringDiameter,
    /** The lines the longest name of the row takes, kept free in every tile so the lines under them stand level. */
    nameLines: Int = 1,
    onOpen: (InsightsScoreTileModel.Destination) -> Unit,
) {
    val hint = localizedString("Double-tap for the breakdown")
    Button({ onOpen(model.destination) }, modifier.clearAndSetSemantics {
        contentDescription = model.spokenLabel
        role = Role.Button
        testTag = "insights.scoreCard.${model.id}"
        onClick(hint) { onOpen(model.destination); true }
    }, style = hlPressable(HLPressableButtonStyle.Hover.lift)) {
        InsightsScoreTileCard(model, ringDiameter = ringDiameter, nameLines = nameLines)
    }
}

object InsightsScoreTile {
    val ringDiameter: Dp = 60.dp

    fun nameLines(names: List<String>): Int = names.maxOfOrNull(ScoreRingTileLabel::lineLimit) ?: 1
}

@Composable
private fun InsightsScoreTileCard(model: InsightsScoreTileModel, ringDiameter: Dp, nameLines: Int) = HLCard(modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        when (val dial = model.dial) {
            is InsightsScoreTileModel.Dial.Score -> HLScoreRingLockup(
                dial.fraction, dial.value, dial.tone, model.statement, isLoad = dial.isLoad, diameter = ringDiameter, accessibilityDetail = model.spokenDetail,
            )
            is InsightsScoreTileModel.Dial.Cycle -> InsightsCycleDial(dial.ring, dial.day, ringDiameter)
        }
        Box(Modifier.fillMaxWidth().bleeding(HLSpace.md).padding(top = HLSpace.sm, bottom = HLSpace.xxs), Alignment.TopCenter) {
            ReservedLines(nameLines, HLTextRole.tileLabel)
            Text(
                model.name, HLTextRole.tileLabel, status = HLText.primary, lineLimit = ScoreRingTileLabel.lineLimit(model.name), minimumScaleFactor = 0.85f,
                multilineTextAlignment = TextAlign.Center,
            )
        }
        Box(Modifier.fillMaxWidth().bleeding(HLSpace.md), Alignment.TopCenter) {
            ReservedLines(1, HLTextRole.footnote)
            model.line?.let {
                Text(it, HLTextRole.footnote, Modifier.testTag("insights.scoreCard.line"), lineLimit = 1, minimumScaleFactor = 0.8f, multilineTextAlignment = TextAlign.Center)
            }
        }
    }
}

/** `ScoreRowReservedLines`: keeps the height of [count] lines free. */
@Composable
private fun ReservedLines(count: Int, role: HLTextRole) = Text(List(maxOf(1, count)) { "X" }.joinToString("\n"), role, Modifier.alpha(0f).clearAndSetSemantics {})

object ScoreRingTileLabel {
    /** A name of one word has no second line to break into. */
    fun lineLimit(`for`: String): Int = if (`for`.trim().any(Char::isWhitespace)) 2 else 1
}

// inlined: ScoreRowTileName, ScoreRowReservedLines, card, dial, name, insetReach, nameMinimumScale, lineMinimumScale: InsightsScoreTileCard
// omitted: allowsTightening: Compose sets a line no closer
// omitted: title, color, reservedText, minimumScale, body: ScoreRingTileLabel as a view, which the row of the start page draws itself, see TodayScoreRow
// inlined: ScoreRowReservedLines, ScoreRowTileName: the name of the tile above keeps two lines
