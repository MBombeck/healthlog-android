package dev.healthlog.android.screens.charts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDrillRow
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.localizedString

/**
 * "Show all measurements" at the end of a metric page. The row says where the
 * entries are when the period has none. [action] opens the list; iOS pushes it
 * from here, by the kind. While that list is a page of the server the row
 * carries the sign of a link that leaves the app.
 */
@Composable
fun DrillDownRow(count: Int, modifier: Modifier = Modifier, hasDataOutsideRange: Boolean = false, leavesApp: Boolean = false, action: () -> Unit) {
    val hint = localizedString("Opens a list of all measurements of this type")
    HLCard(modifier = modifier, layout = HLCardLayout.rows) {
        HlRowLink(action, Modifier.semantics { onClick(hint) { action(); true } }) {
            HLDrillRow(localizedString("Show all measurements"), count, hasEntriesOutsidePeriod = hasDataOutsideRange, leavesApp = leavesApp)
        }
    }
}
// omitted: kind: the caller knows which list it opens
// omitted: MeasurementListScreen: the list of the readings opens in the browser until its package comes
