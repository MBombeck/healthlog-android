package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp

/** The rules of a composer's buttons. */
object HLComposerRules {
    fun canSend(text: String, isBusy: Boolean): Boolean = !isBusy && text.isNotBlank()

    /** Send stands in the row while there is text, and stays (dimmed) while the answer to what was just sent is on its way. */
    fun showsSend(text: String, isBusy: Boolean): Boolean = isBusy || text.isNotBlank()

    /** Lines the field grows to before it scrolls: fewer at the accessibility sizes, so field and keyboard still fit. */
    fun lineLimit(at: DynamicTypeSize): IntRange = if (at.isAccessibilitySize) 1..3 else 1..6
}

object HLComposerDisc {
    enum class Style { quiet, accent }

    /** The visible circle inside the 44 tap area. */
    val diameter: Dp = HLHitTarget.minimum - HLSpace.xs * 2
}

/**
 * The circle of a composer button: 36 inside a tap area of 44. Send and a live
 * microphone are the filled circle, a resting microphone the quiet one.
 * Disabled, it keeps its circle dimmed, so the row never changes its rhythm.
 */
@Composable
fun HLComposerDisc(systemImage: String, style: HLComposerDisc.Style, modifier: Modifier = Modifier) {
    val isEnabled = LocalIsEnabled.current
    val isFilled = style == HLComposerDisc.Style.accent && isEnabled
    Box(modifier.size(HLHitTarget.minimum), Alignment.Center) {
        val disc = if (isFilled) Modifier.background(HLAccent.primary, Circle) else Modifier.background(HLSurface.secondary, Circle).background(SystemColor.secondarySystemFill, Circle)
        Box(disc.size(HLComposerDisc.diameter), Alignment.Center) {
            Image(systemImage, font = Font.hlIcon(HLIconSize.lg), foregroundStyle = if (!isEnabled) HLText.tertiary else if (isFilled) HLSurface.primary else HLText.primary)
        }
    }
}

/**
 * The one input line of a conversation (the coach, a document's chat): the
 * field in front, an optional [accessory] (the microphone) and send behind it,
 * in one quiet container. Send appears only while there is something to send.
 * The caller owns what sending means; the bar asks for it once per tap or return.
 */
@Composable
fun HLComposerBar(
    text: String,
    onChange: (String) -> Unit,
    prompt: String,
    modifier: Modifier = Modifier,
    isBusy: Boolean = false,
    identifier: String = "hl.composer",
    onSend: () -> Unit,
    /** A line about the input itself, inside the container above the field. */
    note: (@Composable () -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    accessory: (@Composable () -> Unit)? = null,
) {
    val send = { if (HLComposerRules.canSend(text, isBusy)) onSend() }
    val lines = HLComposerRules.lineLimit(LocalDynamicTypeSize.current)
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val beat: FiniteAnimationSpec<Float> = if (reduceMotion) tween(150, easing = EaseOut) else swiftUISnappy(duration = 0.22, visibilityThreshold = 0.0005f)
    val shape = RoundedRectangle(HLRadius.md)
    Column(
        modifier
            .fillMaxWidth()
            .testTag(identifier)
            .semantics { isTraversalGroup = true }
            .background(HLSurface.secondary, shape)
            .strokeBorder(HLColor.separator, HLCardSurface.hairlineWidth, shape),
    ) {
        note?.invoke()
        Row(
            Modifier.padding(start = HLSpace.lg, top = HLSpace.sm - HLSpace.xs, end = HLSpace.sm - HLSpace.xs, bottom = HLSpace.sm - HLSpace.xs),
            Arrangement.spacedBy(HLSpace.xs),
            Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).heightIn(min = HLHitTarget.minimum).padding(vertical = HLSpace.md - HLSpace.xs), Alignment.CenterStart) {
                TextField(
                    prompt, text, onChange, Modifier.testTag("$identifier.field").then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
                    Font.hlBody, HLText.primary,
                    growsVertically = true, minLines = lines.first, maxLines = lines.last, enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                )
            }
            accessory?.invoke()
            AnimatedVisibility(
                HLComposerRules.showsSend(text, isBusy),
                enter = if (reduceMotion) fadeIn(beat) else fadeIn(beat) + scaleIn(beat, initialScale = 0.6f),
                exit = if (reduceMotion) fadeOut(beat) else fadeOut(beat) + scaleOut(beat, targetScale = 0.6f),
            ) {
                Button(send, Modifier.testTag("$identifier.send").spoken(localizedString("hl.composer.send"), isSelected = false), HLComposerRules.canSend(text, isBusy)) {
                    HLComposerDisc("arrow.up", HLComposerDisc.Style.accent)
                }
            }
        }
    }
}

// inlined: HLHitTarget.minimum 3 of 4: one square for both
