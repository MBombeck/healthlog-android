package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How a card draws itself. Inset, radius, surface, hairline and shadow are not the caller's to set. */
enum class HLCardStyle {
    /** Filled content card. */
    standard,

    /** Transparent card with a hairline outline. */
    outline,
    ;

    companion object {
        /** Former names of [standard] and [outline]. */
        val elevated: HLCardStyle get() = standard
        val ghost: HLCardStyle get() = outline
    }
}

/** The surface behind every content card: opaque. Glass belongs to the controls above the content. */
enum class HLCardSurface {
    opaque,
    ;

    companion object {
        val content: HLCardSurface = opaque

        /** Width of the hairline around a filled card. */
        val hairlineWidth: Dp = 0.5.dp

        /** Width of the outline of an outlined card. */
        val outlineWidth: Dp = 1.dp
    }
}

/** How a card pads its content. The mode stands at the call; the card does not guess it. */
enum class HLCardLayout {
    /** Free content: the card inset on every side. */
    free,

    /**
     * Rows: half a row spacing above the first and below the last row, so the
     * rows of a card stand on the same grid as the rows of a list. Only where
     * the first and the last element are full rows.
     */
    rows,
}

// omitted: Style, Layout: the enums above are used by their own names

/**
 * The one content card. Without a title it is an envelope around its content;
 * with one it carries a head above it: title, optional subtitle, divider. It
 * carries at most one line of side text; where a review asks for both, the
 * reason stands at the call as [bothSlotsJustification].
 */
@Composable
fun HLCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    footer: String? = null,
    bothSlotsJustification: String? = null,
    style: HLCardStyle = HLCardStyle.standard,
    layout: HLCardLayout = HLCardLayout.free,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Card(title, HLTextRole.cardTitle, modifier, subtitle, footer, style, layout, trailing, content)

/** A card that stands for one thing (a medication, a period): its name in 17 pt. Swift: `HLCard(object:)`. */
@Composable
fun HLObjectCard(
    name: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    footer: String? = null,
    style: HLCardStyle = HLCardStyle.standard,
    layout: HLCardLayout = HLCardLayout.free,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Card(name, HLTextRole.objectName, modifier, subtitle, footer, style, layout, trailing, content)

@Composable
private fun Card(
    title: String?,
    titleRole: HLTextRole,
    modifier: Modifier,
    subtitle: String?,
    footer: String?,
    style: HLCardStyle,
    layout: HLCardLayout,
    trailing: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    // One stack for the content, so a card with several rows is one card.
    val rows = @Composable { rowsModifier: Modifier ->
        HlRowGroup {
            Column(rowsModifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLLayout.rowSpacing), content = content)
        }
    }
    val hasHead = title != null || subtitle != null
    Arriving(modifier.fillMaxWidth().hlCardSurface(style)) {
        when (layout) {
            HLCardLayout.free -> Column(Modifier.padding(HLLayout.cardInset), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                if (title != null) Header(title, titleRole, trailing)
                if (subtitle != null) Text(subtitle, HLTextRole.pageSubtitle)
                if (title != null) Divider(opacity = 0.6f)
                rows(Modifier)
                if (footer != null) HLCardFooter(footer)
            }
            // Head and footer keep the card inset to the card's edge; the row block between them stands at half a row spacing.
            HLCardLayout.rows -> Column(Modifier.padding(horizontal = HLLayout.cardInset)) {
                if (hasHead) {
                    Column(Modifier.padding(top = HLLayout.cardInset, bottom = HLSpace.md), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                        if (title != null) Header(title, titleRole, trailing)
                        if (subtitle != null) Text(subtitle, HLTextRole.pageSubtitle)
                    }
                }
                if (title != null) Divider(opacity = 0.6f)
                rows(Modifier.padding(vertical = HLLayout.rowCardInsetVertical))
                if (footer != null) HLCardFooter(footer, Modifier.padding(top = HLSpace.xs, bottom = HLLayout.cardInset))
            }
        }
    }
}

/** The title row. At an accessibility size the trailing element drops below the title instead of squeezing it. */
@Composable
private fun Header(title: String, role: HLTextRole, trailing: (@Composable () -> Unit)?) {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Text(title, role, Modifier.semantics { heading() })
            trailing?.invoke()
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.sm * 3), verticalAlignment = Alignment.CenterVertically) {
            Text(title, role, Modifier.weight(1f).alignByBaseline().semantics { heading() })
            if (trailing != null) Box(Modifier.alignByBaseline()) { trailing() }
        }
    }
}

/** Footer line of a card: a consequence or a legal note under the rows. */
@Composable
internal fun HLCardFooter(footer: String, modifier: Modifier = Modifier) = Text(footer, HLTextRole.footnote, modifier.padding(top = HLSpace.xs))

/** Surface and shape of a card without its inset, for content that runs to the card's edge. */
fun Modifier.hlCardSurface(style: HLCardStyle = HLCardStyle.standard): Modifier {
    val shape = RoundedRectangle(HLRadius.card)
    return when (style) {
        HLCardStyle.standard -> this
            .hlShadow(HLShadow.cardLight, shape)
            .clip(shape)
            .background(HLSurface.secondary)
            .strokeBorder(HLColor.separator.opacity(0.6), HLCardSurface.hairlineWidth, shape)
        HLCardStyle.outline -> clip(shape).strokeBorder(HLColor.separator, HLCardSurface.outlineWidth, shape)
    }
}
