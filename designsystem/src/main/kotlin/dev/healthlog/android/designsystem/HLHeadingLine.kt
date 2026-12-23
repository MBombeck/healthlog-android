package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A heading stands on one line up to and including xxxLarge: a little too wide,
 * it shrinks a little; still too wide, it is cut at its end. In the
 * accessibility sizes it wraps, because a cut title could no longer be read.
 */
object HLHeadingLine {
    /** How far a heading may shrink before its end is cut off. */
    const val minimumScale = 0.85f

    /** The largest text size in which a heading keeps to one line. */
    val largestOneLineSize: DynamicTypeSize = DynamicTypeSize.xxxLarge

    fun isOneLine(at: DynamicTypeSize): Boolean = at <= largestOneLineSize

    /** One, or none in the accessibility sizes. */
    fun lineLimit(at: DynamicTypeSize): Int? = if (isOneLine(at)) 1 else null

    fun scale(scale: Float = minimumScale, at: DynamicTypeSize): Float = if (isOneLine(at)) scale else 1f
}

// omitted: font: measures the width of a heading for a test of the translations, which iOS runs
// omitted: naturalWidth: see font
// omitted: fits: see font
// omitted: hlHeadingLine: part of Text(role:), and lineLimit and scale above for a heading with its own face

/** Where a heading stands, and so how much room it has on the narrowest window. */
enum class HLHeadingKind {
    /** The large title of a tab or a page ([HLTabHeader]). */
    tabTitle,
    areaHeader,
    groupHeader,

    /** The title of a card, inside its inset. */
    cardTitle,
    cardLabel,

    /** The inline title in the bar of a page or a sheet, between a button on each side. */
    navTitle,
    ;

    /** The width of the line the heading has in a window of [windowWidth]. */
    fun availableWidth(windowWidth: Dp): Dp = when (this) {
        tabTitle, areaHeader, groupHeader -> windowWidth - HLLayout.pageMargin * 2
        cardTitle, cardLabel -> windowWidth - HLLayout.pageMargin * 2 - HLLayout.cardInset * 2
        // The title is centred, so the wider side counts twice.
        navTitle -> windowWidth - (HLLayout.pageMargin + HLLayout.iconButton + HLSpace.sm) * 2
    }

    /** How far the heading may shrink. The bar does not shrink its title. */
    val minimumScale: Float
        get() = when (this) {
            tabTitle -> HLTabHeaderMetrics.minimumTitleScale
            areaHeader, groupHeader, cardTitle, cardLabel -> HLHeadingLine.minimumScale
            navTitle -> 1f
        }

    companion object {
        val smallestWindowWidth: Dp = 320.dp
    }
}
