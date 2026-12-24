package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign

/** A line of facts in a card: the name at the left, the value at the right, below it at the largest sizes. [wrapsLabel] lets the label take a second line beside a value the person wrote. */
@Composable
fun HLSettingsStatRow(label: String, value: String, modifier: Modifier = Modifier, tint: Color = HLText.secondary, wrapsLabel: Boolean = false) = HLRowLayout(
    title = label,
    modifier = modifier,
    configuration = HLRowConfiguration.stat.copy(limitsLines = !wrapsLabel),
    trailing = {
        Text(
            value, font = HLRowValue.Emphasis.setting.font.monospacedDigit(), foregroundStyle = tint,
            multilineTextAlignment = if (LocalDynamicTypeSize.current.isAccessibilitySize) TextAlign.Start else TextAlign.End,
        )
    },
)

// omitted: isIdentifier, valueText, plainValue: a long identifier in a row, for the support card
