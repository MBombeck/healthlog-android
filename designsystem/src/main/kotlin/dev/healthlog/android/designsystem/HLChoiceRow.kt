package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

object HLChoiceRow {
    enum class Mode {
        /** One of several: check mark at the trailing edge. */
        single,

        /** Several of several: circle at the leading edge. */
        multiple,

        /** One of several where nothing is chosen until the person answers: an open circle at the trailing edge of every row, filled on the chosen one. */
        singleOpen,
    }

    enum class Edge { leading, trailing }

    /** The sign a row shows. Null for an unchosen row of a single choice, which shows nothing. */
    fun symbol(mode: Mode, isSelected: Boolean): String? = when (mode) {
        Mode.single -> if (isSelected) "checkmark" else null
        Mode.multiple, Mode.singleOpen -> if (isSelected) "checkmark.circle.fill" else "circle"
    }

    fun edge(`for`: Mode): Edge = if (`for` == Mode.multiple) Edge.leading else Edge.trailing

    /** The standard row that never moves its mark under the title. */
    val configuration: HLRowConfiguration
        get() = HLRowConfiguration.standard.copy(stacking = HLRowConfiguration.Stacking.never)
}

/**
 * A row that is chosen: one form for every choice in the app. One of several
 * shows a check mark at the trailing edge, several of several a circle at the
 * leading one. The whole row takes the tap. [symbol] gives a row of a single
 * choice its glyph, so a list with nothing chosen still reads as a list.
 */
@Composable
fun HLChoiceRow(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    symbol: String? = null,
    isSelected: Boolean,
    mode: HLChoiceRow.Mode = HLChoiceRow.Mode.single,
    enabled: Boolean = true,
    /** See [HLRow]. */
    wraps: Boolean = false,
    action: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    OnChange(isSelected) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val leads = HLChoiceRow.edge(mode) == HLChoiceRow.Edge.leading
    HLRowButton(action, modifier.semantics { if (isSelected) selected = true }, enabled) {
        // The mark keeps its side at every size: under the title it would read as a second line, not as the choice.
        HLRowLayout(
            title = title,
            subtitle = detail,
            indicator = HLRowIndicator.Hidden,
            configuration = HLChoiceRow.configuration.copy(limitsLines = !wraps),
            leading = when {
                leads -> {
                    { Mark(mode, isSelected) }
                }
                symbol != null -> {
                    { HLRowGlyph(symbol) }
                }
                else -> null
            },
            trailing = if (leads) {
                null
            } else {
                { Mark(mode, isSelected) }
            },
        )
    }
}

@Composable
private fun Mark(mode: HLChoiceRow.Mode, isSelected: Boolean) {
    val symbol = HLChoiceRow.symbol(mode, isSelected)
    // Without a sign its place stays, so the title does not move when the mark comes and goes.
    Box(Modifier.alpha(if (symbol == null) 0f else 1f).clearAndSetSemantics {}) {
        Image(
            symbol ?: "checkmark",
            font = if (mode == HLChoiceRow.Mode.single) Font.hlBody.weight(Font.Weight.semibold) else Font.hlTitle3,
            foregroundStyle = if (isSelected) HLText.primary else HLText.tertiary,
        )
    }
}
