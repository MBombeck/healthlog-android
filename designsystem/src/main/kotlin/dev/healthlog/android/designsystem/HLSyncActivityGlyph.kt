package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncSlotGlyph

object HLSyncActivityGlyph {
    /** The leave animation. */
    fun <T> dismissal(): FiniteAnimationSpec<T> = tween(300, easing = EaseOut)

    /** One calm symbol per state: a quiet pointer to the panel, not an alarm. */
    fun symbol(glyph: SyncSlotGlyph): String = when (glyph) {
        SyncSlotGlyph.Syncing -> "arrow.triangle.2.circlepath"
        SyncSlotGlyph.Done -> "checkmark"
        is SyncSlotGlyph.Attention -> when (glyph.attention) {
            is SyncAttention.FailedWrites -> "exclamationmark.icloud"
            SyncAttention.Failed -> "exclamationmark.arrow.triangle.2.circlepath"
            is SyncAttention.Queued -> "icloud.slash"
            is SyncAttention.Stale -> "clock.arrow.circlepath"
        }
    }

    /** The attention glyph has its own, so a test can tell the two apart. */
    fun identifier(glyph: SyncSlotGlyph): String = if (glyph is SyncSlotGlyph.Attention) "sync.attention" else "sync.indicator"

    /** The least hit target. */
    val hitSize: Dp = 44.dp

    /** One turn of the arrows. Apple names no speed for `.rotate`. */
    internal const val turnMilliseconds = 2000
}

/**
 * The one sync slot beside the avatar. Healthy and idle is nothing: no glyph,
 * no room. While a sync runs the arrows turn; on its end they become a check,
 * which shrinks and fades away. What needs attention stays as a calm symbol
 * until it clears. With animations turned off nothing turns or grows, it
 * arrives and leaves by opacity.
 *
 * @param glyph `slotGlyph(now:)` of the store that knows the sync; the caller reads it again on a clock
 * @param action opens the sync status of the page
 */
@Composable
fun HLSyncActivityGlyph(glyph: SyncSlotGlyph?, modifier: Modifier = Modifier, action: () -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val leave = hlAnimation(HLSyncActivityGlyph.dismissal<Float>())
    AnimatedContent(
        glyph,
        modifier,
        transitionSpec = {
            // From one glyph to the next it only fades; into and out of the empty slot it grows as well.
            val scales = !reduceMotion && (initialState == null || targetState == null)
            val enter = if (scales) fadeIn(leave) + scaleIn(leave, initialScale = 0.3f) else fadeIn(leave)
            enter togetherWith (if (scales) fadeOut(leave) + scaleOut(leave, targetScale = 0.3f) else fadeOut(leave)) using null
        },
        contentAlignment = Alignment.Center,
        contentKey = { it?.let(HLSyncActivityGlyph::symbol) },
        label = "sync",
    ) { shown ->
        if (shown != null) {
            Button(action, Modifier.testTag(HLSyncActivityGlyph.identifier(shown)).spoken(SyncActivityCopy.slot(shown), isSelected = false)) {
                Box(Modifier.size(HLSyncActivityGlyph.hitSize), Alignment.Center) { Symbol(shown, turns = shown == SyncSlotGlyph.Syncing && !reduceMotion) }
            }
        }
    }
}

@Composable
private fun Symbol(glyph: SyncSlotGlyph, turns: Boolean) {
    val font = Font.hlSubhead.weight(Font.Weight.semibold)
    val ink = if (glyph == SyncSlotGlyph.Done) HLColor.statusOK else HLText.secondary
    if (!turns) return Image(HLSyncActivityGlyph.symbol(glyph), font = font, foregroundStyle = ink)
    val angle by rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(HLSyncActivityGlyph.turnMilliseconds, easing = LinearEasing)), label = "turn")
    Image(HLSyncActivityGlyph.symbol(glyph), Modifier.graphicsLayer { rotationZ = angle }, font, ink)
}

// omitted: syncState, now: the store is not known here, the caller hands the glyph in
// inlined: font hlSubhead 1 of 2: one font for both symbols
// inlined: symbolEffect: the turn is drawn, the change of the glyph fades
// omitted: sync_activity_a11y_openhint: see accessibilityHint
// omitted: accessibilityHint: TalkBack reads the name of the action
