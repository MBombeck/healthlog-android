package dev.healthlog.android.designsystem

import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import kotlin.math.round

/**
 * One side of a number that changes, [text], and what stands on the [other].
 * The text stays one text, laid out and read as ever; only its drawing takes
 * the digits apart.
 *
 * @param share from 0, not there, to 1, in its place
 */
internal data class RollingDigits(val text: String, val other: String, val share: State<Float>, val arrives: Boolean, val countsDown: Boolean) {
    /**
     * Whether the character at [index] of what is [shown] differs from the other side. Numbers of another length have no
     * place in common, and a text that says more than the number moves as one.
     */
    fun moves(index: Int, shown: String): Boolean = shown != text || other.length != text.length || other[index] != text[index]
}

/** Set by [HlNumericChange], read by every [Text] in it. */
internal val LocalRollingDigits = compositionLocalOf<RollingDigits?> { null }

/** Draws the digits that change on their way and the others where they stand, once: with the side that arrives. */
internal fun ContentDrawScope.drawRolling(digits: RollingDigits, laid: TextLayoutResult?) {
    val share = digits.share.value
    if (laid == null || laid.lineCount != 1 || digits.other == digits.text || digits.arrives && share == 1f) return drawContent()
    val shown = laid.layoutInput.text.text
    val from = if (digits.arrives == digits.countsDown) -1 else 1
    val way = from * (1 - share) * size.height / 2
    // Squared: halfway the two sides lie over each other, and there neither is to be read.
    val ink = (share * share).coerceIn(0f, 1f)
    for (index in shown.indices) {
        val place = laid.getBoundingBox(index)
        val moves = digits.moves(index, shown)
        if (!moves && !digits.arrives) continue
        // Cut at whole pixels: neighbours share the edge, and no seam runs between two digits.
        clipRect(round(place.left), -size.height, round(place.right), size.height * 2) {
            translate(top = if (moves) way else 0f) { drawText(laid, alpha = if (moves) ink else 1f) }
        }
    }
}
