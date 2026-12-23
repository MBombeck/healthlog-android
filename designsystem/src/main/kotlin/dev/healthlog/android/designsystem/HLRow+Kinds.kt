package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.time.Instant

/**
 * `.hlRowLink { destination }` and `.hlRowLink(value:)`: the whole row pushes a
 * page, with the press feedback of every tappable surface and no chevron. The
 * push is [action], which adds the route to the router. In a list iOS hides
 * the system's own chevron this way; there is none to hide here.
 */
@Composable
fun HlRowLink(action: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) = HLRowButton(action, modifier, label = content)

/**
 * One entry of a history: when, where from, what. All entries stand in one
 * `HLCard(layout = rows)`; days are grouped by a section header.
 */
@Composable
fun HLHistoryRow(date: Instant, value: String, modifier: Modifier = Modifier, detail: String? = null, status: HLRowStatus? = null) =
    HLHistoryRow(HLDateFormat.dateTime(date), value, modifier, detail, status)

/** A date line that is already a text ("Today, 08:15"). */
@Composable
fun HLHistoryRow(date: String, value: String, modifier: Modifier = Modifier, detail: String? = null, status: HLRowStatus? = null) =
    HLRow(date, modifier, detail = detail, value = value, status = status)

object HLDrillRow {
    /** What the detail line says. */
    sealed interface Detail {
        /** Entries inside the chosen period. */
        data class InPeriod(val count: Int) : Detail

        /** None in the period, but the full list has some. */
        data object OutsidePeriod : Detail

        /** Nothing recorded at all. */
        data object Empty : Detail

        /** The number is not known yet: no detail line. */
        data object Unknown : Detail

        val text: String?
            @Composable
            get() = when (this) {
                is InPeriod -> localizedString("%lld entries in the period", count)
                OutsidePeriod -> localizedString("Entries outside the period")
                Empty -> localizedString("No entries")
                Unknown -> null
            }

        companion object {
            /** The detail for a count in the period. Null while it is unknown. */
            fun of(count: Int?, hasEntriesOutsidePeriod: Boolean = false): Detail = when {
                count == null -> Unknown
                count > 0 -> InPeriod(count)
                hasEntriesOutsidePeriod -> OutsidePeriod
                else -> Empty
            }
        }
    }
}

/** The menu row at the end of a detail page's history that opens the full list. The caller makes it a link with [HlRowLink]. */
@Composable
fun HLDrillRow(title: String, count: Int?, modifier: Modifier = Modifier, hasEntriesOutsidePeriod: Boolean = false, leavesApp: Boolean = false) =
    HLRow(title, modifier, detail = HLDrillRow.Detail.of(count, hasEntriesOutsidePeriod).text, accessory = if (leavesApp) HLRowAccessory.External else HLRowAccessory.Chevron)
