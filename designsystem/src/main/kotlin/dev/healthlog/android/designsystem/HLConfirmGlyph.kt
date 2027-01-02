package dev.healthlog.android.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics

object HLConfirmGlyph {
    const val defaultSymbol = "checkmark.circle.fill"

    /** Whether the symbol is held undrawn: only while unconfirmed and only where motion is allowed. */
    fun isHeldUndrawn(isConfirmed: Boolean, reduceMotion: Boolean): Boolean = !isConfirmed && !reduceMotion

    /** Undrawn is invisible; without motion there is no undrawn state, so an unconfirmed glyph is hidden instead. */
    fun isVisible(isConfirmed: Boolean, reduceMotion: Boolean): Boolean = isConfirmed || !reduceMotion
}

/** The line a pen takes through the check of the disc, in the units of its drawing, and a little beyond either end. */
private object CheckStroke {
    private val whole = Path().apply {
        moveTo(270f, 452f)
        lineTo(422f, 600f)
        lineTo(690f, 335f)
    }

    /** Covers the check with room to spare. */
    val style = Stroke(118f, join = StrokeJoin.Round)

    /** What is not written yet once [share] of it is. */
    fun rest(share: Float): Path = Path().also { rest ->
        val measure = PathMeasure().apply { setPath(whole, forceClosed = false) }
        measure.getSegment(measure.length * share, measure.length, rest, startWithMoveTo = true)
    }
}

/** The disc comes up past its size and settles, then the check is written into it. */
private val discEasing = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
private const val discEnds = 0.6f
private const val checkBegins = 0.35f

/**
 * The check that confirms a done thing: it is written in one stroke when
 * [isConfirmed] turns true. Another symbol than the check is uncovered in the
 * direction of the writing. Decoration: the control or the text beside it says
 * what happened.
 */
@Composable
fun HLConfirmGlyph(
    isConfirmed: Boolean,
    modifier: Modifier = Modifier,
    systemImage: String = HLConfirmGlyph.defaultSymbol,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val drawn = animateFloatAsState(
        targetValue = if (HLConfirmGlyph.isHeldUndrawn(isConfirmed, reduceMotion) || !HLConfirmGlyph.isVisible(isConfirmed, reduceMotion)) 0f else 1f,
        animationSpec = hlAnimation(tween(450, easing = EaseInOut)),
        label = "draw on",
    )
    val quiet = modifier.clearAndSetSemantics {}
    if (systemImage != HLConfirmGlyph.defaultSymbol) {
        Image(systemImage, quiet.drawWithContent { clipRect(right = size.width * drawn.value) { this@drawWithContent.drawContent() } }, font, foregroundStyle)
        return
    }
    Image(
        systemImage,
        quiet.drawnAt { discEasing.transform((drawn.value / discEnds).coerceIn(0f, 1f)) },
        font, foregroundStyle,
        over = {
            val written = ((drawn.value - checkBegins) / (1 - checkBegins)).coerceIn(0f, 1f)
            if (written < 1) drawPath(CheckStroke.rest(written), foregroundStyle, style = CheckStroke.style)
        },
    )
}

// inlined: symbolEffect: the check is written by hand, see above
