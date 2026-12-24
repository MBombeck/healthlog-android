package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One card of the choice between assistants. `AISourceOption` in :data makes it; this module knows no assistant. */
data class AISourceCard(
    val id: String,
    val symbol: String,
    val title: String,
    val subtitle: String,
    /** Why the card cannot be chosen right now. Null while it can. */
    val reason: String? = null,
    /** The way out of [reason], where there is one. */
    val recovery: String? = null,
)

/** The choice between assistants, the same cards in the setup and in the settings. */
@Composable
fun AISourceChoicePicker(
    options: List<AISourceCard>,
    /** The id of the chosen card. */
    selection: String?,
    onSelect: (AISourceCard) -> Unit,
    modifier: Modifier = Modifier,
    /** Null: the page offers no way out, and the reason stands alone. */
    onRecover: ((AISourceCard) -> Unit)? = null,
) = Column(modifier, Arrangement.spacedBy(HLSpace.md)) {
    for (option in options) {
        AISourceCardView(option, isSelected = option.id == selection, { onSelect(option) }, onRecover?.let { { it(option) } })
    }
}

@Composable
private fun AISourceCardView(option: AISourceCard, isSelected: Boolean, onSelect: () -> Unit, onRecover: (() -> Unit)?) {
    val isDisabled = option.reason != null
    Button(
        onSelect,
        Modifier.testTag("aiSourceChoice.${option.id}").semantics { if (isSelected) selected = true },
        enabled = !isDisabled,
        style = AISourceCardStyle,
    ) {
        val shape = RoundedRectangle(HLRadius.md)
        val large = LocalDynamicTypeSize.current.isAccessibilitySize
        Column(
            Modifier
                .alpha(if (isDisabled) 0.55f else 1f)
                .fillMaxWidth()
                .clip(shape)
                .background(HLColor.surface)
                .strokeBorder(if (isSelected) HLAccent.primary else HLColor.separator.opacity(0.4), if (isSelected) 1.5.dp else 1.dp, shape)
                .padding(HLSpace.md),
            Arrangement.spacedBy(HLSpace.sm),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.Top) {
                IconChip(option.symbol)
                // Beside the symbol the words would keep half a card in large type and break inside.
                if (large) {
                    Spacer(Modifier.weight(1f))
                } else {
                    // `Spacer(minLength:)` with the gap on its other side: it decides where the words break.
                    ChoiceText(option, Modifier.weight(1f).padding(end = HLSpace.md + HLSpace.sm))
                }
                if (!isDisabled) {
                    Image(
                        if (isSelected) "checkmark.circle.fill" else "circle",
                        Modifier.padding(top = HLSpace.xxs).clearAndSetSemantics {},
                        font = Font.system(20.dp, Font.Weight.semibold),
                        foregroundStyle = if (isSelected) HLAccent.primary else HLText.tertiary,
                    )
                }
            }
            if (large) ChoiceText(option, Modifier)
            if (option.reason != null) {
                Column(Modifier.padding(start = if (large) 0.dp else HLHitTarget.minimum + HLSpace.md), Arrangement.spacedBy(HLSpace.xs)) {
                    Text(option.reason, HLTextRole.rowSubtitle)
                    if (option.recovery != null && onRecover != null) {
                        Button(onRecover, Modifier.testTag("aiSourceChoice.${option.id}.recover")) {
                            Text(option.recovery, font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLAccent.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceText(option: AISourceCard, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(HLSpace.xs)) {
    Text(option.title, HLTextRole.objectName)
    Text(option.subtitle, HLTextRole.factLabel)
}

@Composable
private fun IconChip(symbol: String) = Box(
    Modifier.size(HLHitTarget.minimum).clip(RoundedRectangle(HLRadius.sm)).background(HLText.primary.opacity(0.08)).clearAndSetSemantics {},
    Alignment.Center,
) { Image(symbol, font = Font.system(22.dp, Font.Weight.semibold), foregroundStyle = HLText.primary) }

/** Gives a little under the finger, and stays still with animations turned off. */
private object AISourceCardStyle : ButtonStyle {
    @Suppress("ModifierFactoryExtensionFunction")
    @Composable
    override fun modifier(interactionSource: InteractionSource): Modifier {
        val isPressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            if (isPressed && !LocalAccessibilityReduceMotion.current) 0.985f else 1f,
            hlAnimation(swiftUISpring(response = 0.18, dampingFraction = 0.85, visibilityThreshold = 0.0005f)),
            label = "press",
        )
        return Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }
}

// omitted: accessibilityHint: TalkBack says what a tap does
// inlined: PressReportingButtonStyle, pressed: AISourceCardStyle
// inlined: AISourceRecovery, actionTitle, choiceSymbol, choiceTitle, choiceSubtitle: AISourceOption.kt in :data, which knows the modes
// omitted: t_open_settings_3f94, t_on_device_e624, t_generated_privately_on_your_iphone_works_19c3: no assistant answers on the phone itself
