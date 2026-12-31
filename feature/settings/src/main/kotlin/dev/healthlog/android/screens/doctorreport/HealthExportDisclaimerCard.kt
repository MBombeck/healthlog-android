package dev.healthlog.android.screens.doctorreport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString

/** Said before a report or an export leaves the app: informational, not a certified document. With the way to the sources behind its numbers. */
@Composable
fun HealthExportDisclaimerCard(openSources: () -> Unit) = HLCard(localizedString("appstore.disclaimer.card_title"), Modifier.testTag("healthExport.disclaimer")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("export.disclaimer.not_certified"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
        HLSettingsActionRow(localizedString("settings.about.medicalSources"), HLSettingsActionRow.Presents.push, Modifier.testTag("export.disclaimer.sourcesLink"), action = openSources)
    }
}

// inlined: accessibilityIdentifier: the tag of the card
// inlined: MedicalSourcesScreen: openSources, the stack belongs to the page with this card
