package dev.healthlog.android.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** How far what was waited for has come up, null where nothing was. */
private val LocalArrival = compositionLocalOf<State<Float>?> { null }

/**
 * What stands in [content] takes the place of a skeleton. The blocks lie in
 * the column of the caller and keep its spacing, so nothing is put around them:
 * each card keeps its surface, where that of the skeleton was, and what is in
 * it comes up.
 */
@Composable
internal fun HlArrival(afterWaiting: Boolean, content: @Composable () -> Unit) {
    val share = remember { Animatable(if (afterWaiting) 0f else 1f) }
    val beat = hlAnimation(HLMotion.smooth<Float>())
    LaunchedEffect(Unit) { share.animateTo(1f, beat) }
    CompositionLocalProvider(LocalArrival provides if (afterWaiting) share.asState() else null, content = content)
}

/** A surface whose content comes up when it was waited for. A card within it comes up with it, not once more. */
@Composable
internal fun Arriving(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val arrival = LocalArrival.current ?: return Box(modifier, content = content)
    Box(modifier.graphicsLayer { alpha = arrival.value }) { CompositionLocalProvider(LocalArrival provides null) { content() } }
}
