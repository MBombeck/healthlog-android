package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.serverCases
import dev.healthlog.android.stores.InjectionSitePrefsStore
import dev.healthlog.android.util.Task

/** The sites that are not offered for any injection. Beside the medications, because the sheet of a dose opens it too. */
@Composable
fun SettingsInjectionSitesScreen(store: InjectionSitePrefsStore, onBack: () -> Unit) =
    HLNavigationPage(onBack, title = localizedString("Injection sites")) { SettingsInjectionSites(store) }

/** Its content alone, for a page inside a sheet. */
@Composable
fun SettingsInjectionSites(store: InjectionSitePrefsStore) {
    LaunchedEffect(Unit) { store.refresh() }
    HLPage {
        HLCard(localizedString("Allowed sites"), subtitle = localizedString("Sites turned off here are hidden for every injection medication.")) {
            Column(Modifier.fillMaxWidth()) {
                for (site in InjectionSite.serverCases) key(site) {
                    Toggle(
                        !store.isExcluded(site), { Task { store.toggle(site) } },
                        Modifier.padding(vertical = HLSpace.sm).testTag("settings.injectionSites.toggle.${site.rawValue}"),
                    ) { HLRowTitle(site.localizedLabel) }
                }
            }
        }
    }
    HlAcknowledgeAlert(
        localizedString("Could not update injection-site preferences. Please try again."), isPresented = store.error != null, onDismiss = store::clearError,
    )
}
// inlined: HLSpace.md 0 of 1: Toggle lays out its row
