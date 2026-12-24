package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalIsEnabled
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.swiftInt

// The questions. Every one may stay without an answer. A label wraps at every
// size, and from the accessibility sizes on its control stands under it. No row
// draws a card: they stand in the one of their section.

/** Label and control on one line, or the control under the label at the accessibility sizes. */
@Composable
internal fun LifeAdaptiveRow(label: String, modifier: Modifier = Modifier, control: @Composable () -> Unit) {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            HLRowTitle(label)
            control()
        }
    } else {
        Row(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
            HLRowTitle(label, Modifier.weight(1f))
            control()
        }
    }
}

/** One answer out of a list, "no answer" first. */
@Composable
internal fun <Value : Any> LifeChoiceRow(
    label: String,
    options: List<Value>,
    title: (Value) -> String,
    selection: Value?,
    onSelect: (Value?) -> Unit,
    identifier: String,
) = LifeAdaptiveRow(label) {
    MenuPicker(
        label, listOf<Value?>(null) + options, selection, onSelect, { it?.let(title) ?: localizedString("life.noAnswer") }, Modifier.testTag(identifier),
        foregroundStyle = HLText.secondary,
    )
}

/** Yes, no, or no answer. */
@Composable
internal fun LifeBoolRow(label: String, value: Boolean?, onChange: (Boolean?) -> Unit, identifier: String) {
    val yes = localizedString("life.yes")
    val no = localizedString("life.no")
    LifeChoiceRow(label, listOf(true, false), { if (it) yes else no }, value, onChange, identifier)
}

/** Any number of answers out of a list. With as many as [limit] the others cannot be ticked. */
@Composable
internal fun <Value : Any> LifeMultiChoiceRows(
    label: String,
    options: List<Value>,
    title: (Value) -> String,
    selection: List<Value>,
    onChange: (List<Value>) -> Unit,
    identifier: String,
    hint: String? = null,
    limit: Int? = null,
) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
    HLRowTitle(label)
    if (hint != null) Text(hint, font = Font.hlCaption, foregroundStyle = HLText.secondary)
    options.forEachIndexed { index, option ->
        key(option) {
            val isOn = option in selection
            HLChoiceRow(
                title(option), modifier = Modifier.testTag("$identifier.$index"), isSelected = isOn, mode = HLChoiceRow.Mode.multiple,
                enabled = isOn || limit == null || selection.size < limit,
            ) {
                // The answers stay in the order of the list.
                onChange(options.filter { if (it == option) !isOn else it in selection })
            }
        }
    }
}

/** A whole number. What is typed beyond [range] is taken as its end, and the field says so when it is left. */
@Composable
internal fun LifeNumberRow(label: String, range: IntRange, value: Int?, onChange: (Int?) -> Unit, identifier: String) {
    var text by remember { mutableStateOf(value?.toString() ?: "") }
    var focused by remember { mutableStateOf(false) }
    OnChange(value) { _, new -> if (!focused) text = new?.toString() ?: "" }
    // Beside a label, which goes first and takes all it can, the field has its least width; alone on its line its largest.
    val width = if (LocalDynamicTypeSize.current.isAccessibilitySize) Modifier.widthIn(min = 72.dp, max = 140.dp) else Modifier.width(72.dp)
    LifeAdaptiveRow(label) {
        TextField(
            localizedString("life.noAnswer"), text,
            { new ->
                text = new
                onChange(new.filter { it.isDigit() }.swiftInt()?.coerceIn(range))
            },
            width
                .onFocusChanged {
                    if (focused && !it.isFocused) text = value?.toString() ?: ""
                    focused = it.isFocused
                }
                .semantics { contentDescription = label }
                .testTag(identifier),
            font = HLRowValue.Emphasis.setting.font,
            enabled = LocalIsEnabled.current,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            multilineTextAlignment = TextAlign.End,
        )
    }
}

/** Hours in halves, 0 to 24. */
@Composable
internal fun LifeHalfHourRow(label: String, value: Double?, onChange: (Double?) -> Unit, identifier: String) =
    LifeChoiceRow(label, (0..48).map { it / 2.0 }, { HLValueFormat.number(it, fractionDigits = 0..1) }, value, onChange, identifier)

/** A year up to this one, the newest first. */
@Composable
internal fun LifeYearRow(label: String, earliest: Int, value: Int?, onChange: (Int?) -> Unit, identifier: String) {
    val latest = Calendar.current.day(HLClock.now()).year
    LifeChoiceRow(label, (earliest..maxOf(earliest, latest)).reversed().toList(), { "$it" }, value, onChange, identifier)
}
// inlined: LifeRowLabel: HLRowTitle
