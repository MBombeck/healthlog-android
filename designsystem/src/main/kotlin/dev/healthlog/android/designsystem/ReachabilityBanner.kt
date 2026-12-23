package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription

/** Says that the device is offline and the values are the stored ones. Stands at the top, over the page. */
@Composable
fun ReachabilityBanner(isOnline: Boolean, modifier: Modifier = Modifier) {
    fun <T> fade(): FiniteAnimationSpec<T> = tween(250, easing = EaseInOut)
    AnimatedVisibility(
        visible = !isOnline,
        modifier = modifier,
        enter = slideInVertically(hlAnimation(fade())) { -it } + fadeIn(hlAnimation(fade())),
        exit = slideOutVertically(hlAnimation(fade())) { -it } + fadeOut(hlAnimation(fade())),
    ) {
        val spoken = localizedString("Offline. Showing cached values.")
        Row(
            Modifier
                .fillMaxWidth()
                .hlMaterialBackground()
                .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)
                .clearAndSetSemantics { contentDescription = spoken },
            Arrangement.spacedBy(HLSpace.sm, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            Image("wifi.slash", foregroundStyle = HLText.primary)
            Text(localizedString("Offline — showing cached values"), font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLText.primary)
        }
    }
}

// omitted: reachability: the banner reads the flag from BackendAvailability, which listens to the same stream
