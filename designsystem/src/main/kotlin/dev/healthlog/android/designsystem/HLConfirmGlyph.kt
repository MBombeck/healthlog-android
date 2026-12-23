package dev.healthlog.android.designsystem

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics

object HLConfirmGlyph {
    const val defaultSymbol = "checkmark.circle.fill"

    /** Whether the symbol is held undrawn: only while unconfirmed and only where motion is allowed. */
    fun isHeldUndrawn(isConfirmed: Boolean, reduceMotion: Boolean): Boolean = !isConfirmed && !reduceMotion

    /** Undrawn is invisible; without motion there is no undrawn state, so an unconfirmed glyph is hidden instead. */
    fun isVisible(isConfirmed: Boolean, reduceMotion: Boolean): Boolean = isConfirmed || !reduceMotion
}

/**
 * The check that confirms a done thing: it comes on in one stroke when
 * [isConfirmed] turns true. iOS draws the symbol along its own line; here the
 * filled shape is uncovered in the direction the check is written. Decoration:
 * the control or the text beside it says what happened.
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
    val drawn by animateFloatAsState(
        targetValue = if (HLConfirmGlyph.isHeldUndrawn(isConfirmed, reduceMotion) || !HLConfirmGlyph.isVisible(isConfirmed, reduceMotion)) 0f else 1f,
        animationSpec = hlAnimation(tween(450, easing = EaseInOut)),
        label = "draw on",
    )
    Image(
        systemImage,
        modifier.clearAndSetSemantics {}.drawWithContent { clipRect(right = size.width * drawn) { this@drawWithContent.drawContent() } },
        font,
        foregroundStyle,
    )
}

// omitted: symbolEffect: the shape is uncovered in the direction it is written, see above
