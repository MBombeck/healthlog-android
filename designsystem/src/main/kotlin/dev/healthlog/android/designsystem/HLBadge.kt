package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription

object HLBadge {
    enum class Tone { neutral, success, warning, critical, info, purple }

    /** The place decides, not the meaning: in a row and next to a value a status is text, in a head it is a capsule. */
    enum class Form {
        /** A tinted capsule: 12 pt semibold. */
        capsule,

        /** Symbol and text without a capsule: symbol 11 pt semibold, text 12 pt medium. */
        text,
        ;

        val titleFont: Font
            get() = when (this) {
                capsule -> Font.hlCaption.weight(Font.Weight.semibold)
                text -> Font.hlCaption.weight(Font.Weight.medium)
            }
        val iconFont: Font get() = Font.hlCaption2.weight(Font.Weight.semibold)
    }
}

/**
 * A status or a tag. The badge wraps between words; at an accessibility size
 * the capsule becomes a rounded rectangle, so two lines still read as one.
 */
@Composable
fun HLBadge(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    tone: HLBadge.Tone = HLBadge.Tone.neutral,
    form: HLBadge.Form = HLBadge.Form.capsule,
) {
    val spoken = modifier.clearAndSetSemantics { contentDescription = title }
    when (form) {
        HLBadge.Form.capsule -> {
            val shape = if (LocalDynamicTypeSize.current.isAccessibilitySize) RoundedRectangle(HLRadius.sm) else Capsule
            BadgeLabel(
                title,
                icon,
                form,
                foreground(tone),
                spoken.clip(shape).background(background(tone).opacity(0.18)).padding(horizontal = HLSpace.sm, vertical = HLSpace.xs),
            )
        }
        HLBadge.Form.text -> BadgeLabel(title, icon, form, textForeground(tone), spoken)
    }
}

@Composable
private fun BadgeLabel(title: String, icon: String?, form: HLBadge.Form, foregroundStyle: Color, modifier: Modifier) {
    // A capsule centres its symbol; a status line keeps symbol and text on one baseline like the value above it.
    val onBaseline = form == HLBadge.Form.text
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Image(icon, if (onBaseline) Modifier.alignByBaseline() else Modifier, form.iconFont, foregroundStyle)
        Text(title, if (onBaseline) Modifier.alignByBaseline() else Modifier, form.titleFont, foregroundStyle)
    }
}

/** Neutral reads in secondary ink; only the status tones keep their colour. */
internal fun textForeground(tone: HLBadge.Tone): Color = when (tone) {
    HLBadge.Tone.neutral, HLBadge.Tone.info -> HLText.secondary
    HLBadge.Tone.success, HLBadge.Tone.warning, HLBadge.Tone.critical, HLBadge.Tone.purple -> foreground(tone)
}

private fun background(tone: HLBadge.Tone): Color = when (tone) {
    HLBadge.Tone.neutral, HLBadge.Tone.info -> HLText.secondary
    HLBadge.Tone.success -> HLColor.statusOK
    HLBadge.Tone.warning -> HLColor.statusWarn
    HLBadge.Tone.critical -> HLColor.statusBad
    // The name stays from iOS; it means the app's own accent.
    HLBadge.Tone.purple -> HLAccent.userBrandTint
}

private fun foreground(tone: HLBadge.Tone): Color = when (tone) {
    HLBadge.Tone.neutral, HLBadge.Tone.info -> HLText.primary
    HLBadge.Tone.success -> HLColor.statusOK
    HLBadge.Tone.warning -> HLColor.statusWarn
    HLBadge.Tone.critical -> HLColor.statusBad
    HLBadge.Tone.purple -> HLAccent.userBrandTint
}
