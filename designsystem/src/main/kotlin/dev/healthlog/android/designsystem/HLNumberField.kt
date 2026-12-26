package dev.healthlog.android.designsystem

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow

/** How typed text becomes a number and a number becomes text again. */
object HLNumberEntry {
    /** What a field holds. */
    sealed interface State {
        data object Empty : State
        data class Valid(val number: Double) : State

        /** A number, but not one the field takes. */
        data object OutOfRange : State

        /** No number at all. */
        data object Unreadable : State

        val value: Double? get() = (this as? Valid)?.number
        val isRejected: Boolean get() = this == OutOfRange || this == Unreadable
    }

    /** More decimal places than the field has are rounded away. */
    fun state(
        of: String,
        range: ClosedFloatingPointRange<Double>? = null,
        fractionDigits: IntRange? = null,
        locale: Locale = Locale.getDefault(),
    ): State {
        if (of.trimmingWhitespaces().isEmpty()) return State.Empty
        val parsed = LocaleDecimalParser.parse(of, locale) ?: return State.Unreadable
        val scale = 10.0.pow(mostDigits(fractionDigits))
        val scaled = parsed * scale
        // Swift rounds halves away from zero.
        val rounded = (if (scaled < 0) -floor(-scaled + 0.5) else floor(scaled + 0.5)) / scale
        if (range != null && rounded !in range) return State.OutOfRange
        return State.Valid(rounded)
    }

    /**
     * The same for a field that opened with [stored]. Its text can have fewer
     * places than the number: left as it was written, it is still that number.
     * iOS 1.7 sends the rounded one, and looking at a dose of 0.125 changes it.
     */
    fun state(of: String, stored: Double?, range: ClosedFloatingPointRange<Double>?, fractionDigits: IntRange?, locale: Locale): State {
        val read = state(of, range, fractionDigits, locale)
        return if (stored != null && read is State.Valid && of == text(stored, fractionDigits, locale)) State.Valid(stored) else read
    }

    fun value(from: String, range: ClosedFloatingPointRange<Double>? = null, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): Double? =
        state(from, range, fractionDigits, locale).value

    fun isRejected(text: String, range: ClosedFloatingPointRange<Double>? = null, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): Boolean =
        state(text, range, fractionDigits, locale).isRejected

    /** A value as it is edited: with the decimal sign of the language and nothing between the thousands. */
    fun text(`for`: Double?, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): String =
        if (`for` == null) "" else HLValueFormat.number(`for`, fractionDigits = 0..mostDigits(fractionDigits), grouping = false, locale = locale)

    /** "e.g. 30". */
    fun exampleText(`for`: Double?, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): String? =
        if (`for` == null || `for` == 0.0) null else localized("numberfield.example", text(`for`, fractionDigits, locale))

    /** What stands under the row about a text the field does not take. */
    fun message(`for`: State, range: ClosedFloatingPointRange<Double>? = null, fractionDigits: IntRange? = null, locale: Locale = Locale.getDefault()): String? =
        when (`for`) {
            State.Empty, is State.Valid -> null
            State.Unreadable -> localized("numberfield.error.unreadable")
            State.OutOfRange -> if (range == null) {
                localized("numberfield.error.unreadable")
            } else {
                val span = HLNumberFormat.range(text(range.start, fractionDigits, locale), text(range.endInclusive, fractionDigits, locale))
                localized("numberfield.error.outOfRange", span)
            }
        }

    internal fun mostDigits(fractionDigits: IntRange?): Int = max(0, (fractionDigits ?: HLValueFormat.defaultFractionDigits).last)
}

/**
 * The one field for a number: the title at the leading edge, the number and its
 * unit at the trailing one. It says what is wrong only after the person left
 * it: "2" on the way to "200" is no mistake.
 */
@Composable
fun HLNumberField(
    title: String,
    value: Double?,
    onChange: (Double?) -> Unit,
    unit: HLUnit,
    modifier: Modifier = Modifier,
    onState: (HLNumberEntry.State) -> Unit = {},
    range: ClosedFloatingPointRange<Double>? = null,
    fractionDigits: IntRange? = null,
    /** Shown in the empty field as "e.g. 30". */
    example: Double? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    fun entry(text: String) = HLNumberEntry.state(text, stored = value, range, fractionDigits, locale)
    var text by rememberSaveable { mutableStateOf(HLNumberEntry.text(value, fractionDigits, locale)) }
    var isFocused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { onState(entry(text)) }
    // Only a change from outside writes the text anew.
    OnChange(value) { _, new -> if (entry(text).value != new) text = HLNumberEntry.text(new, fractionDigits, locale) }
    OnChange(text) { _, new -> onState(entry(new)) }

    val rejected = !isFocused && entry(text).isRejected
    val message = if (rejected) HLNumberEntry.message(entry(text), range, fractionDigits, locale) else null
    val affix = HLValueFormat.parts(0.0, unit = unit, locale = locale)

    @Composable
    fun Input(alignment: TextAlign, inputModifier: Modifier) = Row(inputModifier) {
        if (affix.leading.isNotEmpty()) UnitText(affix.leading)
        TextField(
            HLNumberEntry.exampleText(example, fractionDigits, locale).orEmpty(),
            text,
            { new ->
                text = new
                val typed = entry(new).value
                if (typed != value) onChange(typed)
            },
            // Under the title the field is as wide as its text, so the unit follows the number.
            (if (alignment == TextAlign.Start) Modifier.width(IntrinsicSize.Max) else Modifier.weight(1f))
                .alignByBaseline()
                .focusRequester(focus)
                .onFocusChanged { isFocused = it.isFocused }
                .semantics {
                    contentDescription = title
                    if (affix.trailing.isNotEmpty() && text.isNotEmpty()) stateDescription = text + affix.trailing
                    if (message != null) error(message)
                },
            Font.hlBody.monospacedDigit(),
            if (rejected) HLColor.statusBad else HLText.primary,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard(range, fractionDigits)),
            multilineTextAlignment = alignment,
        )
        if (affix.trailing.isNotEmpty()) UnitText(affix.trailing)
    }

    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        val row = Modifier.fillMaxWidth().heightIn(min = HLLayout.rowMinHeight).focusesOnTap(focus)
        if (LocalDynamicTypeSize.current.isAccessibilitySize) {
            Column(row, Arrangement.spacedBy(HLSpace.xs)) {
                HLRowTitle(title, Modifier.clearAndSetSemantics {})
                Input(TextAlign.Start, Modifier)
            }
        } else {
            // What stands on one baseline stands at the top of its row, so the row is centred as a whole.
            Box(row, Alignment.CenterStart) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                    HLRowTitle(title, Modifier.clearAndSetSemantics {}.alignByBaseline())
                    Input(TextAlign.End, Modifier.weight(1f).alignByBaseline())
                }
            }
        }
        if (message != null) Box(Modifier.padding(bottom = HLSpace.xs)) { HLFormErrorText(message, font = Font.hlFootnote) }
    }
}

/** A tap anywhere in the row opens the keyboard. */
private fun Modifier.focusesOnTap(focus: FocusRequester): Modifier = pointerInput(focus) { detectTapGestures { focus.requestFocus() } }

@Composable
private fun RowScope.UnitText(text: String) =
    Text(text, Modifier.alignByBaseline().clearAndSetSemantics {}, Font.hlBody, HLText.secondary)

/** The number pads have no minus sign. */
private fun keyboard(range: ClosedFloatingPointRange<Double>?, fractionDigits: IntRange?): KeyboardType = when {
    range != null && range.start < 0 -> KeyboardType.Text
    HLNumberEntry.mostDigits(fractionDigits) == 0 -> KeyboardType.Number
    else -> KeyboardType.Decimal
}

// omitted: focused, formFocus, followsFormFocus, binding: no form on Android moves the focus of a number field from outside
// inlined: bareTextField, textField, row, input, unitText, showsRejection, shownMessage, examplePrompt, publish: the field itself
