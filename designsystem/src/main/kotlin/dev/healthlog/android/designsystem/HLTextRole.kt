package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The roles and their measures are generated: HLTextRole+Spec.kt.
// omitted: hlText: Text(text, role), below

/** The font of the role, growing with the text size. */
val HLTextRole.font: Font
    get() {
        val spec = spec
        val base = Font.system(spec.style, spec.design.font, spec.weight.font)
        return if (spec.fixedDigits) base.monospacedDigit() else base
    }

/** The colour of the role. */
val HLTextRole.color: Color
    get() = spec.tone.color

/**
 * Whether the role is a heading, which keeps to one line up to xxxLarge
 * ([HLHeadingLine]). An object name and the title of an empty state are names
 * and sentences that may wrap.
 */
val HLTextRole.isHeading: Boolean
    get() = when (this) {
        HLTextRole.pageTitle, HLTextRole.columnHeader, HLTextRole.areaHeader, HLTextRole.groupHeader, HLTextRole.cardTitle,
        HLTextRole.homeCardTitle,
        -> true
        else -> false
    }

/** The frozen measures of one text role. */
data class HLTextRoleSpec(
    val style: Font.TextStyle,
    val weight: Weight,
    val tone: Tone,
    val design: Design = Design.standard,
    /** Digits of equal width, so a changing value does not jitter. */
    val fixedDigits: Boolean = false,
    /** Room above, laid out by the building block that owns the role. */
    val before: Dp = 0.dp,
    /** Room below, laid out by the building block that owns the role. */
    val after: Dp = 0.dp,
) {
    enum class Weight(val font: Font.Weight) {
        regular(Font.Weight.regular),
        medium(Font.Weight.medium),
        semibold(Font.Weight.semibold),
        bold(Font.Weight.bold),
    }

    enum class Design(val font: Font.Design) { standard(Font.Design.standard), rounded(Font.Design.rounded) }

    enum class Tone {
        primary,
        secondary,
        tertiary,
        ;

        val color: Color
            get() = when (this) {
                primary -> HLText.primary
                secondary -> HLText.secondary
                tertiary -> HLText.tertiary
            }
    }
}

/**
 * A text with a role, `.hlText(_:)`: the role brings face, weight and colour,
 * a heading role also its one line. [status] is `.hlText(_:status:)`, the
 * role's face in the colour of a state. The role adds no room around the text.
 */
@Composable
fun Text(
    text: String,
    role: HLTextRole,
    modifier: Modifier = Modifier,
    status: Color = role.color,
    lineLimit: Int? = null,
    minimumScaleFactor: Float = 1f,
    multilineTextAlignment: TextAlign = TextAlign.Start,
) {
    val typeSize = LocalDynamicTypeSize.current
    Text(
        text = text,
        modifier = modifier,
        font = role.font,
        foregroundStyle = status,
        lineLimit = lineLimit ?: if (role.isHeading) HLHeadingLine.lineLimit(typeSize) else null,
        minimumScaleFactor = if (role.isHeading) HLHeadingLine.scale(at = typeSize) else minimumScaleFactor,
        multilineTextAlignment = multilineTextAlignment,
    )
}
