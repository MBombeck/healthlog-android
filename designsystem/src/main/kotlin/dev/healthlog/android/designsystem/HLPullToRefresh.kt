package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.healthlog.android.stores.SyncPhase
import dev.healthlog.android.stores.SyncStateReading
import dev.healthlog.android.util.Task
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

object HLPullToRefreshModifier {
    /** How far the content has to be pulled. */
    internal val triggerThreshold = 88.dp
    internal val indicatorHeight = 64.dp

    // omitted: pullDistance, action: the overscroll reports the pull itself, see RubberBandOverscroll
}

/**
 * `.hlPullToRefresh { }`: pull down, let go, and [action] runs beside the
 * handshake of the app with its server. A chevron turns while the finger
 * pulls, a spinner follows, and the green check stands when the shared phase
 * says that the sync has gone through; without that there is no false check.
 * Every scrolling view in [content] is part of it, so it belongs around one.
 */
@Composable
fun HlPullToRefresh(
    action: suspend () -> Unit,
    modifier: Modifier = Modifier,
    syncState: SyncStateReading? = LocalSyncState.current,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val threshold = with(density) { HLPullToRefreshModifier.triggerThreshold.toPx() }
    val band = with(density) { HLPullToRefreshModifier.indicatorHeight.toPx() }
    val haptics = LocalHapticFeedback.current
    val reduceMotion = LocalAccessibilityReduceMotion.current
    var pullDistance by remember { mutableFloatStateOf(0f) }
    var isRefreshing by remember { mutableStateOf(false) }
    var showsConfirmation by remember { mutableStateOf(false) }
    var didArmThisDrag by remember { mutableStateOf(false) }

    val refresh by rememberUpdatedState {
        if (!isRefreshing) {
            isRefreshing = true
            showsConfirmation = false
            // Of the app, not of the page: who goes on to another page still gets what was asked for.
            Task {
                try {
                    coroutineScope {
                        launch { action() }
                        launch { syncState?.handshake() }
                    }
                } finally {
                    isRefreshing = false
                }
            }
        }
    }
    // The shared phase reached "done" while this refresh was under way.
    OnChange(syncState?.phase == SyncPhase.done) { _, done ->
        if (done && (isRefreshing || showsConfirmation)) {
            isRefreshing = false
            showsConfirmation = true
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        } else if (!done) {
            showsConfirmation = false
        }
    }
    val factory = remember(threshold) {
        RubberBandOverscrollFactory { distance ->
            pullDistance = distance
            if (distance >= threshold) {
                didArmThisDrag = true
            } else if (didArmThisDrag && distance < threshold * 0.5f && !isRefreshing) {
                // The finger has let go and the content is on its way back.
                didArmThisDrag = false
                refresh()
            }
            if (distance <= 0f && showsConfirmation && !isRefreshing) showsConfirmation = false
        }
    }
    Box(modifier) {
        CompositionLocalProvider(LocalOverscrollFactory provides factory, content = content)
        val top = with(density) { LocalSafeAreaInsets.current.calculateTopPadding().toPx() }
        // The distance changes with every frame of a pull. What is composed asks only for what follows from it.
        val shown by remember {
            derivedStateOf {
                when {
                    showsConfirmation -> Glyph.confirmation
                    isRefreshing -> Glyph.spinner
                    pullDistance > 1 -> Glyph.pull
                    else -> Glyph.none
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(HLPullToRefreshModifier.indicatorHeight)
                .offset { IntOffset(0, (top - band + min(pullDistance, band + 12.dp.toPx())).roundToInt()) }
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            val beat = hlAnimation(HLMotion.snap<Float>())
            AnimatedContent(shown, transitionSpec = {
                val enter = if (targetState == Glyph.confirmation && !reduceMotion) scaleIn(beat) + fadeIn(beat) else fadeIn(beat)
                enter togetherWith fadeOut(beat)
            }, contentAlignment = Alignment.Center, label = "refresh") { glyph ->
                when (glyph) {
                    Glyph.none -> Unit
                    Glyph.spinner -> ProgressView(tint = HLText.secondary)
                    Glyph.confirmation -> Image("checkmark.circle.fill", font = Font.system(22.dp, Font.Weight.semibold), foregroundStyle = HLColor.statusOK)
                    Glyph.pull -> {
                        val isArmed by remember(threshold) { derivedStateOf { pullDistance >= threshold } }
                        val armed by animateFloatAsState(if (isArmed) 1f else 0f, hlAnimation(HLMotion.smooth()), label = "armed")
                        Image(
                            "chevron.down",
                            Modifier.graphicsLayer {
                                val progress = (pullDistance / threshold).coerceIn(0f, 1f)
                                if (reduceMotion) {
                                    alpha = progress
                                } else {
                                    rotationZ = progress * 180
                                    scaleX = 0.7f + 0.3f * progress
                                    scaleY = scaleX
                                }
                            },
                            Font.system(17.dp, Font.Weight.semibold),
                            HLText.tertiary.blended(HLText.primary, armed.toDouble()),
                        )
                    }
                }
            }
        }
    }
}

private enum class Glyph { none, pull, spinner, confirmation }

/** Which refresh a page has. Both are drawn the same here: there is no system list with a spinner of its own. */
enum class HLRefreshHost {
    scrollView,
    list,
    ;

    enum class Mechanism { appGlyph, system }

    val mechanism: Mechanism
        get() = when (this) {
            scrollView -> Mechanism.appGlyph
            list -> Mechanism.system
        }
}

// omitted: hlRefresh: HlPullToRefresh for both hosts
// omitted: symbolEffect: the check comes on without the bounce, whose size iOS decides and nobody has measured
