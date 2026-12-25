package dev.healthlog.android.screens.dashboard.sub

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.localizedString

/** The way to choose what stands on the page, under the tiles. */
@Composable
fun DashboardQuickActionsFooter(modifier: Modifier = Modifier, onShowCustomize: () -> Unit) = HLCard(modifier = modifier, layout = HLCardLayout.rows) {
    HLRowButton(onShowCustomize, Modifier.testTag("dashboard.quickAction.customize")) {
        HLRow(localizedString("Customize dashboard"), accessory = HLRowAccessory.Chevron, leading = { HLRowGlyph("slider.horizontal.3") })
    }
}
