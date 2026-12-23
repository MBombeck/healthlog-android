package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HLChip {
    /** Height of the capsule. */
    val visibleHeight: Dp = HLLayout.chipHeight

    /** Height of the area that takes the tap. */
    val hitHeight: Dp = HLHitTarget.minimum

    /** How far the tap area reaches past the capsule above and below. Android reaches further on its own. */
    val hitOutset: Dp get() = (hitHeight - visibleHeight) / 2
}

/**
 * The one chip that can be chosen: a filter, a tag, an option out of many. A
 * chip that only shows a state is an [HLStatusPill]. [spokenTitle] is what is
 * read where the visible title is an abbreviation ("Mo" for Monday).
 */
@Composable
fun HLChip(
    title: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    spokenTitle: String? = null,
    systemImage: String? = null,
    enabled: Boolean = true,
    action: () -> Unit,
) {
    val sharesWidth = LocalHlChipSharesWidth.current
    // At the accessibility sizes a long name takes a second line instead of ending in an ellipsis.
    val wraps = LocalDynamicTypeSize.current.isAccessibilitySize
    // The corners of a 32 pt capsule; they stay when the chip grows with its text.
    val outline = androidx.compose.foundation.shape.RoundedCornerShape(HLChip.visibleHeight / 2)
    val surface = if (isSelected) Modifier.background(HLSelectedSurface.fill, outline) else Modifier.strokeBorder(HLColor.separator, 1.dp, outline)
    val ink = if (isSelected) HLSelectedSurface.ink else HLText.primary
    Button(
        action,
        modifier.semantics {
            if (isSelected) selected = true
            if (spokenTitle != null) contentDescription = spokenTitle
        },
        enabled,
    ) {
        Row(
            (if (sharesWidth) Modifier.fillMaxWidth() else Modifier)
                .then(surface)
                .defaultMinSize(minWidth = if (sharesWidth) Dp.Unspecified else HLChip.hitHeight, minHeight = HLChip.visibleHeight)
                .padding(horizontal = if (sharesWidth) HLSpace.xs else HLSpace.md, vertical = if (wraps) HLSpace.xs else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(HLSpace.xs, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (systemImage != null) Image(systemImage, font = Font.hlFootnote.weight(Font.Weight.semibold), foregroundStyle = ink)
            Text(title, Modifier.weight(1f, fill = false), Font.hlSubhead, ink, lineLimit = if (wraps) null else 1)
        }
    }
}

/** How a control that is chosen is drawn: the tint as its surface, the ground of the page as its ink. "On" is one picture. */
internal object HLSelectedSurface {
    val fill: Color get() = HLText.primary
    val ink: Color get() = HLSurface.primary
}

/** `true` inside an [HLChipRow] that stands on one line: its chips fill the share of the width the row gives them. */
internal val LocalHlChipSharesWidth = compositionLocalOf { false }

object HLChipRow {
    /** Room between two chips of the row. */
    val gap: Dp get() = HLSpace.xs
}

/** A fixed set of chips that share one line evenly (the seven days of the week). It becomes a flow as soon as they no longer fit. */
@Composable
fun HLChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) = ViewThatFits(
    modifier,
    listOf<@Composable () -> Unit>(
        { CompositionLocalProvider(LocalHlChipSharesWidth provides true) { HLEqualWidthRow(HLChipRow.gap, content = content) } },
        { HLFlowLayout(content = content) },
    ),
)

// omitted: HLChipHitShape, outset, path: the platform widens a small tap area by itself
