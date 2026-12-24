package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

object HLCompactActionPair {
    /** The height the button draws at the standard text size. */
    val baseVisualHeight: Dp = 32.dp

    /** The least height that takes a tap. */
    val hitHeight: Dp = HLHitTarget.minimum

    /** The width of every button at the standard text size, the web's (76 by 32). */
    val buttonWidth: Dp = 76.dp

    /** The least room between a label and the button's edge. */
    val labelInset: Dp = 4.dp
    val cornerRadius: Dp = HLSpace.sm

    /** How strongly the accent tints the main button's fill. */
    const val tintOpacity = 0.22

    val primaryFill: Color get() = HLAccent.primary.opacity(tintOpacity)
    val secondaryFill: Color get() = HLSurface.tertiary

    fun labelInk(isPrimary: Boolean): Color = if (isPrimary) HLText.primary else HLText.secondary

    /** The main label, the size of the row's state line and semibold. The label budget is measured in this face. */
    val labelFont: Font get() = HLTextRole.tileLabel.font
    val secondaryLabelFont: Font get() = HLTextRole.rowSubtitle.font

    /** Whether a label of [width], measured at the standard text size, fits the button with its inset. Every label of every language has to. */
    fun labelFits(width: Dp): Boolean = ceil(width.value).dp + labelInset * 2 <= buttonWidth

    /** The width of the whole pair at a button width. */
    fun pairWidth(buttonWidth: Dp = this.buttonWidth, hasSecondary: Boolean = true): Dp = if (hasSecondary) buttonWidth * 2 + HLLayout.buttonGap else buttonWidth
}

/**
 * Two compact actions at the end of a row: the secondary one on a neutral grey
 * fill with a regular label, the main one on a fill tinted with the accent with
 * a semibold one. For a list of small decisions (the ask card of the start
 * page), where a filled button per row would be louder than its row. Drawn 32
 * high and tapped on 44, every button equally wide in every row and language,
 * so the buttons stand in two columns down a card.
 *
 * @param secondaryTitle null leaves the main action alone at the trailing edge
 * @param sharesWidth equal halves of the offered width, for the stacked row of the accessibility sizes
 * @param subject what the two act on, for somebody who hears the buttons of several rows
 */
@Composable
fun HLCompactActionPair(
    primaryTitle: String,
    secondaryTitle: String?,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
    sharesWidth: Boolean = false,
    isPending: Boolean = false,
    subject: String? = null,
) {
    // The fixed width grows with the text, so a label fits at every size.
    val width = if (sharesWidth) null else scaledMetric(HLCompactActionPair.buttonWidth, relativeTo = Font.TextStyle.caption)
    val buttons = @Composable {
        if (secondaryTitle != null) {
            CompactButton(secondaryTitle, subject, isPrimary = false, width, !isPending, "hl.compactAction.secondary", onSecondary)
        } else if (width == null) {
            // The half the secondary action has in every other row.
            Box(Modifier)
        }
        CompactButton(primaryTitle, subject, isPrimary = true, width, !isPending, "hl.compactAction.primary", onPrimary)
    }
    if (sharesWidth) HLEqualWidthRow(HLLayout.buttonGap, modifier, buttons) else Row(modifier, Arrangement.spacedBy(HLLayout.buttonGap), Alignment.CenterVertically) { buttons() }
}

@Composable
private fun CompactButton(title: String, subject: String?, isPrimary: Boolean, width: Dp?, enabled: Boolean, identifier: String, action: () -> Unit) =
    Button(action, Modifier.testTag(identifier).spoken(HLTileAction.spoken(title, subject), isSelected = false), enabled, hlPressable()) {
        // Drawn at 32, tapped on 44.
        Box(Modifier.heightIn(min = HLCompactActionPair.hitHeight), Alignment.Center) {
            Box(
                (if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
                    .background(if (isPrimary) HLCompactActionPair.primaryFill else HLCompactActionPair.secondaryFill, RoundedRectangle(HLCompactActionPair.cornerRadius))
                    .heightIn(min = scaledMetric(HLCompactActionPair.baseVisualHeight, relativeTo = Font.TextStyle.subheadline))
                    .padding(horizontal = if (width == null) HLSpace.xs else 0.dp),
                Alignment.Center,
            ) {
                Text(
                    title, font = if (isPrimary) HLCompactActionPair.labelFont else HLCompactActionPair.secondaryLabelFont,
                    foregroundStyle = HLCompactActionPair.labelInk(isPrimary), lineLimit = 1,
                )
            }
        }
    }

/**
 * The text budget of a row with a compact pair: the server words a title and a
 * state line of at most these many characters, so the row stands on one line on
 * a phone [referenceWidth] wide. A text beyond it is not cut, the card stacks.
 */
object HLAskRowBudget {
    const val titleCharacters = 14
    const val metaCharacters = 16

    /** The window the budget is measured against. */
    val referenceWidth: Dp = 360.dp

    /** Room between the text and the pair. */
    val pairGap: Dp = 8.dp

    /** The room the text has on one line, in a row [rowWidth] wide with the pair at its end. */
    fun textRoom(rowWidth: Dp, pairWidth: Dp): Dp = (rowWidth - pairGap - pairWidth).coerceAtLeast(0.dp)
}
// omitted: visualHeight, scaledWidth: scaledMetric where they are used
