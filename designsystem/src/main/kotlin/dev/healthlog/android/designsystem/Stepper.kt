package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** `Stepper(value:in:step:)`: the label, and minus and plus on one capsule of 94 x 32. A finger that stays on one of them goes on counting. */
@Composable
fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier, step: Int = 1, label: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(end = HLSpace.sm)) { label() }
        Row(Modifier.background(SystemColor.tertiarySystemFill, Capsule).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            StepButton("minus", stringResource(R.string.stepper_decrement), value - step >= range.first) { onChange(value - step) }
            Box(Modifier.size(1.dp, 18.dp).background(SystemColor.separator))
            StepButton("plus", stringResource(R.string.stepper_increment), value + step <= range.last) { onChange(value + step) }
        }
    }
}

@Composable
private fun StepButton(symbol: String, label: String, enabled: Boolean, action: () -> Unit) = Button(
    action,
    Modifier.semantics { contentDescription = label }.repeatsWhileHeld(enabled, action),
    enabled,
    SystemButtonStyle,
) {
    Box(Modifier.width(46.5.dp).height(32.dp).alpha(if (enabled) 1f else 0.35f), contentAlignment = Alignment.Center) {
        Image(symbol, font = Font.system(17.dp, Font.Weight.medium), foregroundStyle = SystemColor.label)
    }
}

/** `UIStepper.autorepeat`, which is on: after half a second a held button counts ten steps a second until the finger leaves or the range ends. */
@Composable
private fun Modifier.repeatsWhileHeld(enabled: Boolean, action: () -> Unit): Modifier {
    val isEnabled by rememberUpdatedState(enabled)
    val act by rememberUpdatedState(action)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pause = 500L
            while (true) {
                try {
                    val up = withTimeout(pause) { waitForUpOrCancellation(PointerEventPass.Initial) }
                    // The tap that ends a hold is no step of its own.
                    if (pause != 500L) up?.consume()
                    break
                } catch (_: PointerEventTimeoutCancellationException) {
                    if (isEnabled) act()
                    pause = 100L
                }
            }
        }
    }
}
