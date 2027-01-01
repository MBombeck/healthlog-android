package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A pill at the foot of the screen after something was deleted or marked, with
 * the way back. Black with white words in both appearances, as wide as what it
 * says. A tap beside "Undo" sends it away; what was done then stands.
 */
@Composable
fun HLUndoToast(message: String, ttlSeconds: Int, onUndo: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val undo = localizedString("undo.action.undo")
    val spoken = localizedString("undo.toast.a11y.label", message, ttlSeconds)
    Button(
        onDismiss,
        modifier.testTag("hl.undoToast").semantics {
            contentDescription = spoken
            // It comes without being asked for, so it is read out.
            liveRegion = LiveRegionMode.Polite
            customActions = listOf(
                CustomAccessibilityAction(undo) {
                    onUndo()
                    true
                },
            )
        },
    ) {
        // Beside large words the button leaves no room for them, so it goes under them.
        val stacked = HLAdaptiveStack.isStacked(at = LocalDynamicTypeSize.current)
        val shape = if (stacked) RoundedRectangle(26.dp) else Capsule
        val words = @Composable {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Image("arrow.uturn.backward.circle.fill", font = Font.hlBody, foregroundStyle = Color.White.opacity(0.85))
                Text(message, font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = Color.White)
            }
        }
        val button = @Composable {
            Button(onUndo, Modifier.testTag("hl.undoToast.undo")) {
                Text(
                    undo,
                    Modifier.background(Color.White.opacity(0.18), Capsule).padding(horizontal = HLSpace.md, vertical = HLSpace.xs),
                    Font.hlSubhead.weight(Font.Weight.semibold),
                    Color.White,
                )
            }
        }
        val pill = Modifier
            .hlShadow(HLShadow.card, shape)
            .background(HLColor.inkScrim, shape)
            .strokeBorder(Color.White.opacity(0.12), 0.5.dp, shape)
            .heightIn(min = 52.dp)
            .padding(start = HLSpace.lg, end = HLSpace.sm, top = HLSpace.sm, bottom = HLSpace.sm)
        if (stacked) {
            Column(pill, Arrangement.spacedBy(HLSpace.xs), Alignment.End) {
                words()
                button()
            }
        } else {
            Row(pill, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { words() }
                button()
            }
        }
    }
}

/**
 * The slot of `AuthenticatedShell`: centred at the foot, above the pages and
 * below the sheets, up from the edge with a spring and down again. [action] is
 * what can be undone at the moment; what it said stays readable while it goes.
 */
@Composable
fun <Action : Any> HLUndoToastSlot(action: Action?, message: (Action) -> String, ttlSeconds: (Action) -> Int, onUndo: () -> Unit, onDismiss: () -> Unit) {
    var last by remember { mutableStateOf(action) }
    if (action != null) last = action
    Box(Modifier.fillMaxSize().padding(LocalSafeAreaInsets.current), contentAlignment = Alignment.BottomCenter) {
        val reduceMotion = LocalAccessibilityReduceMotion.current
        val fade: FiniteAnimationSpec<Float> = if (reduceMotion) tween(300) else HLMotion.spring()
        AnimatedVisibility(
            action != null,
            enter = fadeIn(fade) + if (reduceMotion) EnterTransition.None else slideInVertically(HLMotion.spring()) { it },
            exit = fadeOut(fade) + if (reduceMotion) ExitTransition.None else slideOutVertically(HLMotion.spring()) { it },
        ) {
            last?.let { HLUndoToast(message(it), ttlSeconds(it), onUndo, onDismiss, Modifier.padding(horizontal = HLSpace.lg).padding(bottom = HLSpace.md)) }
        }
    }
}
