package dev.healthlog.android.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * `Picker { }.pickerStyle(.segmented)`: the choices side by side on a track of
 * 32 pt, the chosen one on a capsule that glides over. [spokenLabel] is what a
 * screen reader hears where the words are an abbreviation.
 */
@Composable
fun <T> SegmentedPicker(
    options: List<T>,
    selection: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    spokenLabel: @Composable (T) -> String = label,
) {
    val haptics = LocalHapticFeedback.current
    val isEnabled = enabled && LocalIsEnabled.current
    val chosen = options.indexOf(selection)
    // Counted in segments: how wide one is, only the layout knows.
    val lens by animateFloatAsState(chosen.coerceAtLeast(0).toFloat(), hlAnimation(UnmeasuredMotion.segment()), label = "segment")
    Layout(
        content = {
            Box(
                if (chosen < 0) {
                    Modifier
                } else {
                    Modifier
                        .padding(2.dp)
                        .hlShadow(ShadowToken(Color.Black.opacity(0.08), radius = 3.dp, x = 0.dp, y = 1.dp), Capsule)
                        .background(if (HLAppearance.colorScheme == ColorScheme.dark) Color(hex = 0x636366) else Color.White, Capsule)
                },
            )
            for (option in options) {
                val spoken = spokenLabel(option)
                val isSelected = option == selection
                Box(
                    Modifier
                        .selectable(
                            selected = isSelected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = isEnabled,
                            role = Role.Tab,
                            onClick = {
                                if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(option)
                            },
                        )
                        .semantics { contentDescription = spoken }
                        .padding(horizontal = HLSpace.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    // A segment keeps its type at every text size, as the system's does.
                    Text(
                        label(option),
                        font = Font.system(13.dp, if (isSelected) Font.Weight.semibold else Font.Weight.medium),
                        foregroundStyle = SystemColor.label,
                        lineLimit = 1,
                        minimumScaleFactor = 0.7f,
                        multilineTextAlignment = TextAlign.Center,
                    )
                }
            }
        },
        modifier.fillMaxWidth().alpha(if (isEnabled) 1f else 0.5f).height(32.dp).background(SystemColor.tertiarySystemFill, Capsule).selectableGroup(),
    ) { measurables, constraints ->
        val segment = constraints.maxWidth / options.size.coerceAtLeast(1).toFloat()
        val placeables = measurables.map { it.measure(Constraints.fixed(segment.roundToInt(), constraints.maxHeight)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, it -> it.place(if (index == 0) (segment * lens).roundToInt() else (index - 1) * segment.roundToInt(), 0) }
        }
    }
}

/** `Picker(selection:) { } label: { HLRowTitle(…) }` in a form: the title at the left, the chosen value in the room it leaves. */
@Composable
fun <T> Picker(
    title: String,
    options: List<T>,
    selection: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    detail: (T) -> String? = { null },
    systemImage: ((T) -> String)? = null,
) = Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    HLRowTitle(title)
    Box(Modifier.weight(1f, fill = false).padding(start = HLSpace.lg)) {
        MenuPicker(title, options, selection, onSelect, label, enabled = enabled, detail = detail, systemImage = systemImage)
    }
}

/**
 * `Picker { }.pickerStyle(.menu)`: the chosen value with the menu sign; a tap
 * lists the choices with a check at the chosen one. Read as [title] with the
 * value.
 */
@Composable
fun <T> MenuPicker(
    title: String,
    options: List<T>,
    selection: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    font: Font = Font.hlBody,
    foregroundStyle: Color = HLText.primary,
    /** The system's picker keeps its value on one line and cuts it in the middle. */
    wraps: Boolean = false,
    /** A second line of a choice, only in the menu. */
    detail: (T) -> String? = { null },
    /** `Label(_:systemImage:)` as the choice: its symbol stands in the list, not at the value. */
    systemImage: ((T) -> String)? = null,
) = MenuPicker(title, listOf(MenuPickerGroup(null, options)), selection, onSelect, label, modifier, enabled, font, foregroundStyle, wraps, detail, systemImage)

/** `Section` inside a picker: choices under a small title of their own. */
class MenuPickerGroup<T>(val title: String?, val options: List<T>)

/** The same with its choices in groups. */
@Composable
@JvmName("MenuPickerOfGroups")
fun <T> MenuPicker(
    title: String,
    groups: List<MenuPickerGroup<T>>,
    selection: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    font: Font = Font.hlBody,
    foregroundStyle: Color = HLText.primary,
    wraps: Boolean = false,
    detail: (T) -> String? = { null },
    systemImage: ((T) -> String)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val value = label(selection)
    val titles = groups.map { group -> group.options.map { label(it) } }
    Menu(
        content = {
            groups.forEachIndexed { place, group ->
                Section(group.title) {
                    group.options.forEachIndexed { index, option ->
                        Button(titles[place][index], systemImage?.invoke(option), isSelected = option == selection, subtitle = detail(option)) {
                            if (option != selection) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(option)
                        }
                    }
                }
            }
        },
        modifier = modifier.semantics {
            contentDescription = title
            stateDescription = listOfNotNull(value, detail(selection)).joinToString(", ")
        },
        enabled = enabled,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) { MenuPickerLabel(value, font, foregroundStyle, wraps) }
    }
}

/** The words and the sign of a menu that chooses. */
@Composable
private fun RowScope.MenuPickerLabel(value: String, font: Font, foregroundStyle: Color, wraps: Boolean) {
    Text(value, Modifier.weight(1f, fill = false).alignByBaseline(), font, foregroundStyle, if (wraps) null else 1, truncationMode = TextOverflow.MiddleEllipsis)
    HLMenuSign(Modifier.alignByBaseline(), ink = foregroundStyle)
}
