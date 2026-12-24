package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import java.time.Instant

/**
 * The one card of the latest reading, at the head of every page that shows a
 * series: the number in the hero role with its unit small and quiet beside it,
 * what stands to it (the change, the range verdict) at the top right, and under
 * it when the reading was taken. What only one page knows about the reading
 * follows below in the same card ([details]). The heading stands above the
 * card, never inside.
 *
 * @param number null where the page has none
 * @param identifier names the figure for a test
 */
@Composable
fun HLReadingHero(
    number: String?,
    modifier: Modifier = Modifier,
    unit: String? = null,
    date: String? = null,
    identifier: String? = null,
    status: (@Composable () -> Unit)? = null,
    details: (@Composable () -> Unit)? = null,
) = HLCard(modifier = modifier) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        // From the accessibility sizes on the status stands under the value: beside it one of the two broke into single letters.
        if (HLReadingHeroStyle.stacksStatus(LocalDynamicTypeSize.current)) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                Figure(number, unit, identifier)
                status?.invoke()
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) { Figure(number, unit, identifier) }
                status?.invoke()
            }
        }
        if (date != null) Text(date, HLReadingHeroStyle.dateRole)
        details?.invoke()
    }
}

/** Number and unit on one line and one baseline. The number shrinks before it would break inside itself. */
@Composable
private fun Figure(number: String?, unit: String?, identifier: String?) {
    val spoken = HLReadingHeroStyle.spoken(number, unit) ?: localizedString("No data")
    Row(
        // Read together, "2.1 mg/L", as every value of the app.
        Modifier.clearAndSetSemantics {
            contentDescription = spoken
            if (identifier != null) testTag = identifier
        },
        Arrangement.spacedBy(HLSpace.xs),
    ) {
        Text(
            number ?: HLValueFormat.placeholder, HLReadingHeroStyle.numberRole, Modifier.weight(1f, fill = false).alignByBaseline(),
            lineLimit = 1, minimumScaleFactor = HLReadingHeroStyle.numberMinimumScaleFactor,
        )
        if (number != null && !unit.isNullOrEmpty()) Text(unit, HLReadingHeroStyle.unitRole, Modifier.alignByBaseline(), lineLimit = 1)
    }
}

/** The hero's fixed parts, so a test and a page can name them. */
object HLReadingHeroStyle {
    val numberRole = HLTextRole.heroValue
    val unitRole = HLTextRole.valueUnit
    val dateRole = HLTextRole.rowSubtitle

    /** How far the one-line number may shrink before it would wrap. */
    const val numberMinimumScaleFactor = 0.5f

    /** From the accessibility sizes on, the status stands below the value. */
    fun stacksStatus(size: DynamicTypeSize): Boolean = size.isAccessibilitySize

    /**
     * Weekday, day and time of a reading; `hasTime = false` for a value of a
     * whole day. A reading of another year names its year, so an old value never
     * passes for this year's.
     */
    fun dateText(date: Instant, hasTime: Boolean = true, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current, defaults: UserDefaults = UserDefaults.standard): String =
        HLDateFormat.current(defaults).spelledDateTime(date, "EEEEMMMd", hasTime, now, calendar, defaults)

    /** Number and unit as they are read, null without a number. */
    fun spoken(number: String?, unit: String?): String? = when {
        number == null -> null
        unit.isNullOrEmpty() -> number
        else -> "$number $unit"
    }
}

// omitted: HLReadingHeroZoom, zoom, namespace, id, matchedTileGeometry: the number grows out of its tile on iOS; a page here slides over the one below it
// omitted: hlFillsColumn, fillsColumn: beside a higher column on a wide iPad page, see HLPage.kt
// inlined: figure: Figure
