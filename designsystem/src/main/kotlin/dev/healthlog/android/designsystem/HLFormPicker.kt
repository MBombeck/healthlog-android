package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

object HLFormPicker {
    /** From the first accessibility size on, title and value stand one above the other. */
    fun stacks(at: DynamicTypeSize): Boolean = at.isAccessibilitySize
}

/**
 * A form row that picks one of several values from a menu: the row title on the
 * left, the chosen value with the menu sign on the right. From the
 * accessibility sizes on the value stands under the title and wraps.
 */
@Composable
fun <Value> HLFormPicker(
    title: String,
    selection: Value,
    onSelect: (Value) -> Unit,
    options: List<Value>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** A second line of a choice, only in the menu. */
    detail: (Value) -> String? = { null },
    systemImage: ((Value) -> String)? = null,
    label: @Composable (Value) -> String,
) {
    val row = modifier.fillMaxWidth().heightIn(min = HLLayout.rowMinHeight)
    if (HLFormPicker.stacks(LocalDynamicTypeSize.current)) {
        Column(row, verticalArrangement = Arrangement.spacedBy(HLSpace.xs, Alignment.CenterVertically)) {
            HLRowTitle(title)
            MenuPicker(
                title, options, selection, onSelect, label, enabled = enabled, font = HLRowValue.Emphasis.setting.font,
                foregroundStyle = HLRowValue.Emphasis.setting.tint, wraps = true, detail = detail, systemImage = systemImage,
            )
        }
    } else {
        Picker(title, options, selection, onSelect, label, row, enabled, detail, systemImage)
    }
}

// omitted: haptic: MenuPicker ticks
// inlined: HLSpace.xs 1 of 2, HLSpace.sm 0 of 1, font hlFootnote 0 of 1: MenuPicker and Picker draw the arrows and the row
// inlined: HLMenuLabel: MenuPicker draws the word and the sign
