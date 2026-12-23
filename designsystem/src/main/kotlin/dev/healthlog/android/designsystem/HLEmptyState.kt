package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp

object HLEmptyState {
    /** Gap between the header above and the symbol. */
    val topGap: Dp get() = HLSpace.xl
}

/**
 * The one empty-state lockup: a symbol, a title, at most one sentence, at most
 * one action (a secondary [HLButton]). It stands directly on the page, never
 * inside a card, in the middle of the area it is given.
 */
@Composable
fun HLEmptyState(icon: String, title: String, modifier: Modifier = Modifier, message: String? = null, actions: (@Composable () -> Unit)? = null) {
    // A host that offers no height keeps the lockup as tall as its content.
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().padding(start = HLLayout.pageMargin, top = HLEmptyState.topGap, end = HLLayout.pageMargin, bottom = HLSpace.lg),
            verticalArrangement = Arrangement.spacedBy(HLSpace.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(icon, Modifier.clearAndSetSemantics {}, Font.hlIcon(HLIconSize.hero, Font.Weight.medium), HLText.tertiary)
            Text(title, HLTextRole.emptyTitle, Modifier.semantics { heading() }, multilineTextAlignment = TextAlign.Center)
            if (message != null) Text(message, HLTextRole.emptyMessage, multilineTextAlignment = TextAlign.Center)
            if (actions != null) Box(Modifier.padding(top = HLSpace.xs).widthIn(max = HLLayout.actionMaxWidth)) { actions() }
        }
    }
}

/** `.containerCentered()` */
@Composable
internal fun ContainerCentered(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
