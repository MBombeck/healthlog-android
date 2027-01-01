package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** A status under a row value: symbol and text, without a capsule. The only status a list row carries. */
data class HLRowStatus(val title: String, val icon: String? = null, val tone: HLBadge.Tone = HLBadge.Tone.neutral) {
    @Composable
    internal fun Badge() = HLBadge(title, icon = icon, tone = tone, form = HLBadge.Form.text)
}

/**
 * The one control or indicator at the right edge of a row. A data row (a
 * value, an entry, an object) carries none: the whole row is the tap target.
 * The chevron is for menu rows only.
 */
sealed interface HLRowAccessory {
    data object None : HLRowAccessory

    /** A menu row that opens a page or a picker, never a row that shows a value. */
    data object Chevron : HLRowAccessory

    /** The row leaves the app. */
    data object External : HLRowAccessory

    /** The row opens or closes content under it. */
    data class Expand(val expanded: Boolean) : HLRowAccessory

    /** The row is the label of a menu. */
    data object Menu : HLRowAccessory

    /** The row does something else and the symbol says what. */
    data class Symbol(val name: String) : HLRowAccessory

    /** A switch. A row with a switch shows no value. */
    data class Toggle(val isOn: Boolean, val onChange: (Boolean) -> Unit) : HLRowAccessory

    val indicator: HLRowIndicator
        get() = when (this) {
            None, is Toggle -> HLRowIndicator.Hidden
            Chevron -> HLRowIndicator.Disclosure
            External -> HLRowIndicator.Symbol(HLRowIndicator.externalSymbol)
            is Expand -> HLRowIndicator.Expand(expanded)
            Menu -> HLRowIndicator.Symbol("ellipsis")
            is Symbol -> HLRowIndicator.Symbol(name)
        }
}

/** The detail line of a row from several side facts (date, count, source, type), joined by ", ". */
object HLRowDetail {
    /** Empty and missing parts drop out; with none left there is no line. */
    fun joined(parts: List<String?>): String? = parts.mapNotNull { it?.trim() }.filter { it.isNotEmpty() }.ifEmpty { null }?.joinToString(", ")

    /** The joined line for the `detail` of [HLRow]. */
    fun text(vararg parts: String?): String? = joined(parts.toList())
}

/**
 * The one list row of the app: an optional symbol in the 26 pt column, beside
 * it the title and one detail line, on the right the value with at most one
 * status under it and at most one accessory. At the accessibility sizes title
 * and detail wrap, and the right side moves under the left.
 */
@Composable
fun HLRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    value: String? = null,
    status: HLRowStatus? = null,
    accessory: HLRowAccessory = HLRowAccessory.None,
    /** A drill row's count is a fact, not a reading. */
    valueEmphasis: HLRowValue.Emphasis = HLRowValue.Emphasis.reading,
    /** `.hlScoreBand(_:)` on the value: the ink of a band. Null keeps the ink of a value. */
    valueTint: Color? = null,
    /** What the value lacks, quiet behind it. */
    valueNote: String? = null,
    /** A task or a question is read to its end, a name in a list may be cut. iOS cuts both. */
    wraps: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) = HLRowLayout(
    title = title,
    modifier = modifier,
    subtitle = detail,
    indicator = accessory.indicator,
    // The switch keeps its own width; the text gives way to it.
    configuration = if (accessory is HLRowAccessory.Toggle) {
        HLRowConfiguration(trailingFit = HLRowConfiguration.TrailingFit.intrinsic, keepsValueLine = false)
    } else {
        HLRowConfiguration.standard.copy(limitsLines = !wraps)
    },
    leading = leading,
    trailing = when {
        accessory is HLRowAccessory.Toggle -> {
            { Toggle(accessory.isOn, accessory.onChange, Modifier.semantics { contentDescription = title }) }
        }
        value != null || status != null -> {
            { HLRowValue(value, emphasis = valueEmphasis, status = status, tint = valueTint ?: valueEmphasis.tint, note = valueNote) }
        }
        else -> null
    },
)

/** A data row as one button: the whole row takes the tap and gives the press feedback of every tappable surface. */
@Composable
fun HLRowButton(action: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: @Composable () -> Unit) =
    Button(action, modifier, enabled, HLPressableButtonStyle.hlRow, label = label)
