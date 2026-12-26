package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The column every step of the setup stands in: at most [HLLayout.onboardingColumnWidth] wide, centred beyond it; on a phone the whole width. */
object HLOnboardingColumn {
    /** The width of the column in a container [containerWidth] wide. */
    fun width(containerWidth: Dp): Dp = containerWidth.coerceIn(0.dp, HLLayout.onboardingColumnWidth)

    /** The room on each side of the column, zero up to the column width. */
    fun sideInset(containerWidth: Dp): Dp = ((containerWidth - width(containerWidth)) / 2).coerceAtLeast(0.dp)
}

/**
 * The frame of a step of the setup: one scrolling column and the step's actions
 * pinned in the bottom bar of the same column. The step brings its own margins.
 * The page scrolls throughout, so no step can cut its actions off on a short
 * window or at a large text size.
 *
 * @param bar null for a step that keeps its actions in its content (the address and the sign-in, whose button follows the field it confirms)
 */
@Composable
fun HLOnboardingPage(
    modifier: Modifier = Modifier,
    bar: (@Composable ColumnScope.() -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = @Composable { inner: Modifier -> ScrollView(inner, scrollState, dismissesKeyboard = true) { Column(Modifier.hlOnboardingColumn(), content = content) } }
    if (bar == null) return scroll(modifier)
    HlBottomBar(bar, modifier, columnWidth = HLLayout.onboardingColumnWidth) { barHeight ->
        // The bar stands above the system's own and the keyboard already.
        val insets = LocalSafeAreaInsets.current
        CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(top = insets.calculateTopPadding(), bottom = barHeight)) { scroll(Modifier) }
    }
}

/** `.hlOnboardingColumn()`: up to [HLLayout.onboardingColumnWidth] wide, centred beyond it. For the head and the progress bar above the page of a step. */
fun Modifier.hlOnboardingColumn(): Modifier = fillMaxWidth().wrapContentWidth().widthIn(max = HLLayout.onboardingColumnWidth).fillMaxWidth()

/** `.hlOnboardingTitle()`: the one title of a step. It wraps rather than being cut: a step's title is a short sentence that has to be read whole. */
@Composable
fun HLOnboardingTitle(title: String, modifier: Modifier = Modifier, multilineTextAlignment: TextAlign = TextAlign.Start) =
    Text(title, modifier.semantics { heading() }, Font.hlLargeTitle, HLText.primary, multilineTextAlignment = multilineTextAlignment)

// inlined: hlOnboardingTitle: HLOnboardingTitle
