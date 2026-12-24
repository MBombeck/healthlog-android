package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLIconTextRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.absoluteString

/** What this app is, the medical notice for good, and the links. */
@Composable
fun SettingsAboutScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("About")) {
    HLPage {
        IdentityCard(container)
        HLCard(
            localizedString("appstore.disclaimer.card_title"), Modifier.testTag("settings.about.disclaimerCard"),
            subtitle = localizedString("appstore.disclaimer.card_subtitle"), footer = localizedString("appstore.disclaimer.footer"),
            bothSlotsJustification = "The call to read this and the note about an emergency are two statements that both have to stand.",
        ) {
            HLIconTextRow("stethoscope", localizedString("appstore.disclaimer.not_for_diagnosis"))
            HLIconTextRow("cross.case.fill", localizedString("appstore.disclaimer.consult_doctor"))
            HLIconTextRow("function", localizedString("appstore.disclaimer.methodology"))
        }
        LinksCard(container)
        SupportCard(container)
    }
}

@Composable
private fun IdentityCard(container: AppContainer) = HLCard("HealthLog") {
    Box(Modifier.fillMaxWidth().padding(bottom = HLSpace.xs), Alignment.Center) {
        Image(painterResource(R.drawable.brand_mark), contentDescription = null, Modifier.size(56.dp).clip(RoundedRectangle(HLRadius.sm)))
    }
    HLSettingsStatRow(localizedString("Version"), container.environment.appVersion)
    // Not in the catalogue; iOS shows the key.
    HLSettingsStatRow("Build", container.environment.buildNumber)
    HLSettingsStatRow(localizedString("Bundle ID"), Bundle.main.bundleIdentifier ?: localizedString("Unknown"))
}

@Composable
private fun LinksCard(container: AppContainer) = HLCard(localizedString("Links"), layout = HLCardLayout.rows) {
    val openURL = LocalUriHandler.current
    // The policy of the person's own server, not somebody else's.
    container.configuredServer.privacyPolicyURL?.let { url ->
        HLSettingsActionRow(localizedString("Privacy policy"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.about.privacyLink")) {
            openURL.openUri(url.absoluteString)
        }
    }
    HLSettingsActionRow(localizedString("Documentation"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.about.docsLink")) {
        openURL.openUri("https://docs.healthlog.dev")
    }
    HLSettingsActionRow(localizedString("settings.about.medicalSources"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.about.medicalSourcesLink")) {
        container.appRouter.morePath += MoreRoute.medicalSources
    }
    HLSettingsActionRow(localizedString("settings.about.licenses"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.about.licensesLink")) {
        container.appRouter.morePath += SettingsRoute.licenses
    }
}

// inlined: supportInfoState, supportCard: SettingsAboutScreen+SupportInfo.kt
// inlined: privacyPolicyURL, linkRow, buildMetadata, appVersionString, buildNumberString, bundleIdentifierString: read in place
// omitted: HLRowLayout, hlText, t_not_available_67a9: the row of a link without a server; somebody signed in always has one
// inlined: unknownValue: read in place; somebody signed in always has a server
// inlined: MedicalSourcesScreen: pushed as a route
// inlined: SettingsLicensesScreen: pushed as a route
// omitted: role footnote 0 of 1: of the row without a server, see above
