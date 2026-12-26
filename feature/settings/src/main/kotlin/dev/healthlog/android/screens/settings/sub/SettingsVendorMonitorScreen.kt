package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.localizedString

/**
 * A blood pressure monitor of any make: its own app writes to Health Connect,
 * and from there the readings come here. Three steps, and the way to the one
 * switch they hang on.
 */
@Composable
fun SettingsVendorMonitorScreen(openHealthAccess: () -> Unit, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("devices.vendorApp.title")) {
    HLPage {
        HLCard(localizedString("devices.vendorApp.steps.title")) {
            Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                VendorMonitorPath.steps.forEachIndexed { index, step ->
                    // A sentence, so it wraps, with its number in the column of the symbols.
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLRowMetrics.gap)) {
                        HLRowGlyph("${index + 1}.circle", tint = HLAccent.userBrandTint)
                        HLRowTitle(localizedString(step), Modifier.weight(1f))
                    }
                }
            }
        }
        HLCard(footer = localizedString("devices.vendorApp.brands")) {
            HLSettingsActionRow(
                localizedString("devices.vendorApp.healthLink"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.vendorMonitor.healthLink"), icon = "heart.fill",
                action = openHealthAccess,
            )
        }
    }
}

object VendorMonitorPath {
    val steps: List<String> = listOf("devices.vendorApp.step.measure", "devices.vendorApp.step.write", "devices.vendorApp.step.pickUp")
}

// inlined: stepRow: the row above
// omitted: isOffered, showsEmptyStateHint: offered where the phone has Health Connect, see SettingsIntegrationsScreen and MeasurementListScreen
