package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.models.SleepRatingLevel

object HLSleepRatingFaces {
    /** The line of a face: the web's two units of 24, a touch lighter so it stands at the weight of a body symbol. */
    fun strokeWidth(glyph: Dp): Dp = maxOf(1.5.dp, glyph * (1.75f / 24))

    /** How a face looks while a rating is on its way. */
    const val disabledOpacity = 0.6f
}

/**
 * The five faces of the own night rating: one row, best on the left, no words.
 * The chosen face is the value; each carries its level's name for a screen
 * reader. Drawn after the web's line faces: the lowest level is a worn-out
 * face, not an angry one.
 *
 * @param selection null for an unrated night
 */
@Composable
fun HLSleepRatingFaces(selection: SleepRatingLevel?, modifier: Modifier = Modifier, isEnabled: Boolean = true, onSelect: (SleepRatingLevel) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val name = localizedString("sleep.rating.label")
    OnChange(selection) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    Row(
        modifier.fillMaxWidth().testTag("sleep.rating.faces").semantics {
            isTraversalGroup = true
            contentDescription = name
        },
        Arrangement.spacedBy(HLSpace.sm),
    ) {
        for (level in SleepRatingLevel.shownOrder) Face(level, chosen = selection == level, isEnabled, Modifier.weight(1f)) { onSelect(level) }
    }
}

@Composable
private fun Face(level: SleepRatingLevel, chosen: Boolean, isEnabled: Boolean, modifier: Modifier, select: () -> Unit) {
    val outline = RoundedRectangle(HLRadius.button)
    val glyph = scaledMetric(24.dp)
    val ink = if (chosen) HLSelectedSurface.ink else HLColor.textSecondary
    Button(select, modifier.testTag("sleep.rating.face.${level.rawValue}").spoken(level.label, chosen), isEnabled, hlPressable()) {
        Box(
            Modifier
                .alpha(if (isEnabled) 1f else HLSleepRatingFaces.disabledOpacity)
                .fillMaxWidth()
                .heightIn(min = scaledMetric(HLHitTarget.minimum))
                .then(if (chosen) Modifier.background(HLSelectedSurface.fill, outline) else Modifier.strokeBorder(HLColor.separator, 1.dp, outline)),
            Alignment.Center,
        ) {
            Spacer(
                Modifier.size(glyph).drawBehind {
                    drawPath(hlSleepRatingFace(level, size), ink, style = Stroke(HLSleepRatingFaces.strokeWidth(glyph).toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                },
            )
        }
    }
}

/** One face, drawn on the web's 24-unit grid and scaled to its frame (`HLSleepRatingFace`). */
internal fun hlSleepRatingFace(level: SleepRatingLevel, size: Size): Path {
    val unit = size.minDimension / 24
    val origin = Offset(size.width / 2 - 12 * unit, size.height / 2 - 12 * unit)
    fun x(value: Float) = origin.x + value * unit
    fun y(value: Float) = origin.y + value * unit
    return Path().apply {
        fun line(fromX: Float, fromY: Float, toX: Float, toY: Float) {
            moveTo(x(fromX), y(fromY))
            lineTo(x(toX), y(toY))
        }
        fun curve(fromX: Float, fromY: Float, controlX: Float, controlY: Float, toX: Float, toY: Float) {
            moveTo(x(fromX), y(fromY))
            quadraticTo(x(controlX), y(controlY), x(toX), y(toY))
        }
        addOval(Rect(Offset(x(2f), y(2f)), Size(20 * unit, 20 * unit)))
        // The eyes: dots, or for the tired face two short lids.
        if (level == SleepRatingLevel.veryPoor) {
            line(8f, 9f, 10f, 9f)
            line(14f, 9f, 16f, 9f)
        } else {
            for (eye in listOf(9f, 15f)) line(eye, 9f, eye + 0.01f, 9f)
        }
        when (level) {
            SleepRatingLevel.veryGood -> {
                // An open laugh: a flat top, a round bottom.
                line(6f, 13f, 18f, 13f)
                quadraticTo(x(12f), y(23f), x(6f), y(13f))
            }
            SleepRatingLevel.good -> curve(8f, 14f, 12f, 17.5f, 16f, 14f)
            SleepRatingLevel.fair -> line(8f, 15f, 16f, 15f)
            SleepRatingLevel.poor -> curve(16f, 16f, 12f, 12.5f, 8f, 16f)
            SleepRatingLevel.veryPoor -> line(8f, 15f, 16f, 15f)
        }
    }
}
// omitted: faceHeight, glyphSize: scaledMetric where they are used
// inlined: HLSleepRatingFace, path, point: hlSleepRatingFace
