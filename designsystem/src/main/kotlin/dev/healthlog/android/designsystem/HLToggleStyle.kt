package dev.healthlog.android.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

// omitted: hl: the style of every switch; there is no other one to choose from

object HLToggleStyle {
    /** The colour of the track when the switch is on. */
    val onTint: Color get() = SystemColor.systemGreen
}

/**
 * The switch the system draws on iOS, in its measures: a track of 61 x 28 with
 * a white knob of 37 x 24. Without a label, as `.labelsHidden()`: the row it
 * stands in names it.
 */
@Composable
fun Toggle(isOn: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val isEnabled = enabled && LocalIsEnabled.current
    ToggleTrack(isOn, isEnabled, modifier.toggle(isOn, isEnabled, onChange))
}

/**
 * The same with a label at the left. The whole line is one switch for a screen
 * reader, as on iOS, and here it also takes the tap.
 */
@Composable
fun Toggle(isOn: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: @Composable () -> Unit) {
    val isEnabled = enabled && LocalIsEnabled.current
    Row(modifier.fillMaxWidth().toggle(isOn, isEnabled, onChange), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(end = HLSpace.sm)) { label() }
        ToggleTrack(isOn, isEnabled)
    }
}

@Composable
internal fun Modifier.toggle(isOn: Boolean, isEnabled: Boolean, onChange: (Boolean) -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return toggleable(
        value = isOn,
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = isEnabled,
        role = Role.Switch,
        onValueChange = {
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onChange(it)
        },
    )
}

@Composable
internal fun ToggleTrack(isOn: Boolean, isEnabled: Boolean, modifier: Modifier = Modifier) {
    // Both are read where they are drawn: a switch on its way composes nothing.
    val track = animateColorAsState(if (isOn) HLToggleStyle.onTint else SystemColor.tertiarySystemFill, hlAnimation(UnmeasuredMotion.track()), label = "track")
    val knob = animateDpAsState(if (isOn) 22.dp else 2.dp, hlAnimation(UnmeasuredMotion.knob()), label = "knob")
    Box(
        modifier.alpha(if (isEnabled) 1f else 0.5f).size(61.dp, 28.dp).drawBehind { drawOutline(Capsule.createOutline(size, layoutDirection, this), track.value) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset { IntOffset(knob.value.roundToPx(), 0) }
                .hlShadow(ShadowToken(Color.Black.opacity(0.12), radius = 2.dp, x = 0.dp, y = 1.dp), Capsule)
                .size(37.dp, 24.dp)
                .background(Color.White, Capsule),
        )
    }
}
